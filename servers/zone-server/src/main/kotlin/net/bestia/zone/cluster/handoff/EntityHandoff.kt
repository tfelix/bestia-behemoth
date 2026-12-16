package net.bestia.zone.cluster.handoff

import io.github.oshai.kotlinlogging.KotlinLogging
import io.micrometer.core.instrument.MeterRegistry
import net.bestia.zone.cluster.CellTable
import net.bestia.zone.cluster.WorldCells
import net.bestia.zone.cluster.ghost.GhostBand
import net.bestia.zone.cluster.link.LinkSelf
import net.bestia.zone.cluster.link.LinkStream
import net.bestia.zone.cluster.link.LinkTopic
import net.bestia.zone.cluster.link.LinkWatcher
import net.bestia.zone.cluster.link.NodeLink
import net.bestia.zone.cluster.relay.RoutingOutMessageHandler
import net.bestia.zone.ecs.codec.EntityCodec
import net.bestia.zone.ecs.codec.EntityImage
import net.bestia.zone.ecs.codec.EntityStaysException
import net.bestia.zone.ecs.core.World
import net.bestia.zone.identity.ecs.Account
import net.bestia.zone.entity.VanishEntitySMSG
import net.bestia.zone.message.EntityUpdate
import net.bestia.zone.message.StateBatchSMSG
import net.bestia.zone.movement.ecs.Position
import net.bestia.zone.persistence.HandoverBarrier
import net.bestia.zone.persistence.Persistent
import net.bestia.zone.util.EntityId
import net.bestia.zone.world.stream.ChunkEntityVisibility
import org.springframework.stereotype.Component
import java.util.concurrent.CompletableFuture

/**
 * The sending side of a handoff. An entity that stands on another node's ground is given to that node: who
 * simulates an entity follows from where it stands.
 *
 * The entity leaves this world before the other node answers, so at no time two nodes simulate it. Until
 * the answer its image is kept here. A saved entity is offered only once this node's writes about it are in
 * the database. Without an answer it is offered again, and after [MAX_TRIES] it comes back into this world.
 *
 * Entities of a player do not go this way yet: their session has to change its node with them.
 */
@Component
class EntityHandoff(
  private val world: World,
  private val band: GhostBand,
  private val cells: CellTable,
  private val worldCells: WorldCells,
  private val self: LinkSelf,
  private val codec: EntityCodec,
  private val barrier: HandoverBarrier,
  private val standing: ChunkEntityVisibility,
  private val link: NodeLink,
  private val clients: RoutingOutMessageHandler,
  meters: MeterRegistry,
) : LinkWatcher {

  private class Leaving(val offer: HandoffOffer, val to: Int, var isWritten: Boolean) {
    var tries = 0
    var isBusy = false
  }

  /** Entities that left this world and are not yet known to live in another. */
  private val leaving = HashMap<EntityId, Leaving>()

  /** Entities that hold state of this node. Named once in the log, then left alone. */
  private val staying = HashSet<EntityId>()

  private val taken = meters.counter("zone.handoffs", "outcome", "taken")
  private val cameBack = meters.counter("zone.handoffs", "outcome", "came_back")

  @Volatile
  private var leavingCount = 0

  init {
    meters.gauge("zone.handoffs.leaving", this) { it.leavingCount.toDouble() }
  }

  /** On the tick, between the systems. */
  fun round(world: World) {
    if (band.hasNeighbours()) {
      // An entity waits in this world for a node that is away: here it is simulated, in a kept image it is not.
      val reachable = link.connectedPeers().mapTo(HashSet()) { it.nodeId }
      crossers(world).filter { (_, to) -> to in reachable }.forEach { (id, to) -> letGo(world, id, to) }
    }

    leaving.filterValues { !it.isBusy }.keys.forEach { carryOn(world, it) }
    leavingCount = leaving.size
  }

  private fun crossers(world: World): List<Pair<EntityId, Int>> {
    val crossers = ArrayList<Pair<EntityId, Int>>()
    world.query(Position::class).without(Account::class).each { id ->
      val chunk = standing.chunkAt(get<Position>().toVec3L())
      val owner = cells.ownerOf(worldCells.ofColumn(chunk.x, chunk.y))
      if (owner != null && owner != self.nodeId && id !in staying) crossers += id to owner
    }

    return crossers
  }

  private fun letGo(world: World, id: EntityId, to: Int) {
    val image = try {
      codec.encode(world, id)
    } catch (e: EntityStaysException) {
      staying += id
      LOG.warn { "Entity $id stands on ground of node $to and cannot be given to it: ${e.message}" }
      return
    }
    val chunk = standing.chunkAt(world.get(id, Position::class)!!.toVec3L())
    val viewers = standing.seenAcrossBorder(id).toLongArray()

    val isSaved = world.has(id, Persistent::class)
    if (isSaved) barrier.saveBeforeLeaving(world, listOf(id))
    world.evict(id)
    leaving[id] = Leaving(HandoffOffer(image, chunk.x, chunk.y, viewers), to, isWritten = !isSaved)
  }

  private fun carryOn(world: World, id: EntityId) {
    val entity = leaving[id] ?: return
    if (entity.tries >= MAX_TRIES) {
      comeBack(world, id)
      return
    }

    entity.tries++
    entity.isBusy = true
    if (entity.isWritten) offer(id, entity) else awaitWritten(id)
  }

  /** The wait blocks, so it runs off the tick. */
  private fun awaitWritten(id: EntityId) {
    CompletableFuture.supplyAsync { barrier.awaitWritten() }.whenComplete { isWritten, _ ->
      world.post {
        leaving[id]?.let {
          it.isWritten = isWritten == true
          it.isBusy = false
        }
      }
    }
  }

  private fun offer(id: EntityId, entity: Leaving) {
    link.call(entity.to, LinkTopic.HANDOFF, entity.offer.encode()).whenComplete { answer, failure ->
      // An answer that cannot be read counts as none, so the entity is asked for again and not kept for ever.
      val read = if (failure == null) runCatching { HandoffAnswer.decode(answer) }.getOrNull() else null
      world.post { answered(this, id, read) }
    }
  }

  /** @param answer null when the call failed; the entity may live there all the same */
  private fun answered(world: World, id: EntityId, answer: HandoffAnswer?) {
    val entity = leaving[id] ?: return

    when (answer) {
      null -> entity.isBusy = false
      HandoffAnswer.NotMyGround -> comeBack(world, id)
      is HandoffAnswer.Taken -> {
        leaving.remove(id)
        taken.increment()
        tellItIsGone(id, answer.unseen)
      }
    }
  }

  private fun comeBack(world: World, id: EntityId) {
    val entity = leaving.remove(id) ?: return
    cameBack.increment()

    // Its ghost stands here: the other node took it and only the answer was lost.
    if (world.isGhost(id)) return

    LOG.warn { "Entity $id comes back: node ${entity.to} did not take it" }
    codec.decode(world, entity.offer.image)
    // It stands on ground nobody here holds, so this node shows it to nobody until it is taken or walks back.
    tellItIsGone(id, entity.offer.viewers)
  }

  private fun tellItIsGone(id: EntityId, accountIds: LongArray) {
    if (accountIds.isEmpty()) return

    val vanish = EntityUpdate(id, listOf(VanishEntitySMSG(id, VanishEntitySMSG.VanishKind.OUT_OF_SIGHT)))
    val frame = StateBatchSMSG(OUTSIDE_THE_TICK, listOf(vanish)).toBnetEnvelope().toByteArray()
    clients.sendEncoded(accountIds.toList(), frame)
  }

  override fun peerLost(nodeId: Int, stream: LinkStream) {
    if (stream != LinkStream.CALLS) return

    world.post { leaving.filterValues { it.to == nodeId }.keys.toList().forEach { comeBack(this, it) } }
  }

  private companion object {
    val LOG = KotlinLogging.logger { }

    /** A call and a wait for the database each take their own time; this many without success is enough. */
    const val MAX_TRIES = 4
    const val OUTSIDE_THE_TICK = 0L
  }
}
