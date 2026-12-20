package net.bestia.zone.cluster.handoff

import io.github.oshai.kotlinlogging.KotlinLogging
import io.micrometer.core.instrument.MeterRegistry
import net.bestia.protocol.EnvelopeProto.Envelope
import net.bestia.zone.cluster.CellTable
import net.bestia.zone.cluster.WorldCells
import net.bestia.zone.cluster.ghost.GhostBand
import net.bestia.zone.cluster.link.LinkSelf
import net.bestia.zone.cluster.link.LinkStream
import net.bestia.zone.cluster.link.LinkTopic
import net.bestia.zone.cluster.link.LinkWatcher
import net.bestia.zone.cluster.link.NodeLink
import net.bestia.zone.cluster.relay.GatewayRoutes
import net.bestia.zone.cluster.relay.MovingSessions
import net.bestia.zone.cluster.relay.RemoteSessions
import net.bestia.zone.cluster.relay.RoutingOutMessageHandler
import net.bestia.zone.ecs.codec.EntityCodec
import net.bestia.zone.ecs.codec.EntityStaysException
import net.bestia.zone.ecs.core.World
import net.bestia.zone.entity.VanishEntitySMSG
import net.bestia.zone.identity.ecs.Account
import net.bestia.zone.message.ClientSockets
import net.bestia.zone.message.EntityUpdate
import net.bestia.zone.message.StateBatchSMSG
import net.bestia.zone.movement.ecs.Position
import net.bestia.zone.persistence.HandoverBarrier
import net.bestia.zone.persistence.Persistent
import net.bestia.zone.session.ConnectionInfoService
import net.bestia.zone.session.LocalClientInbound
import net.bestia.zone.session.NoActiveSessionException
import net.bestia.zone.util.EntityId
import net.bestia.zone.world.stream.ChunkEntityVisibility
import org.springframework.stereotype.Component
import java.util.concurrent.CompletableFuture

/**
 * The sending side of a handoff. An entity that stands on another node's ground is given to that node: who
 * simulates an entity follows from where it stands.
 *
 * A player in play goes as a group: the master, the entity it drives, and its bestias on the same ground,
 * together with the session. The session follows the master. A bestia the player does not drive crosses alone,
 * before or after its master, and is a part of the session only on the node the master is played on.
 *
 * The entities leave this world before the other node answers, so at no time two nodes simulate them. Until
 * the answer their images are kept here. Saved entities are offered only once this node's writes about them
 * are in the database. Without an answer they are offered again, and after [MAX_TRIES] they come back into
 * this world.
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
  private val sockets: ClientSockets,
  private val sessions: ConnectionInfoService,
  private val played: PlayedSessions,
  private val moving: MovingSessions,
  private val routes: GatewayRoutes,
  private val remote: RemoteSessions,
  private val inbound: LocalClientInbound,
  meters: MeterRegistry,
  private val watchers: List<HandoffWatcher> = emptyList(),
) : LinkWatcher {

  private class Crosser(val id: EntityId, val to: Int, val accountId: Long?)

  private class Leaving(val offer: HandoffOffer, val to: Int, var isWritten: Boolean) {
    var tries = 0
    var isBusy = false
  }

  /** What left this world and is not yet known to live in another, by the id of its first entity. */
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
      val (owned, unowned) = crossers(world).filter { it.to in reachable }.partition { it.accountId != null }
      unowned.forEach { letGo(world, listOf(it.id), it.to, accountId = null) }
      owned.groupBy { it.accountId!! }.forEach { (accountId, entities) -> letGoOf(world, accountId, entities) }
    }

    leaving.filterValues { !it.isBusy }.keys.forEach { carryOn(world, it) }
    leavingCount = leaving.size
  }

  private fun crossers(world: World): List<Crosser> {
    val crossers = ArrayList<Crosser>()
    world.query(Position::class).each { id ->
      val chunk = standing.chunkAt(get<Position>().toVec3L())
      val owner = cells.ownerOf(worldCells.ofColumn(chunk.x, chunk.y))
      if (owner != null && owner != self.nodeId && id !in staying) {
        crossers += Crosser(id, owner, world.get(id, Account::class)?.accountId)
      }
    }

    return crossers
  }

  private fun letGoOf(world: World, accountId: Long, entities: List<Crosser>) {
    val (masterId, activeId) = try {
      sessions.getSelectedMasterEntityId(accountId) to sessions.getActiveEntityId(accountId)
    } catch (_: NoActiveSessionException) {
      // Nobody plays them here, so each is where its ground says, like any other entity.
      entities.forEach { letGo(world, listOf(it.id), it.to, accountId = null) }
      return
    }

    // The session follows the master, and only together with the entity the player drives.
    val to = entities.firstOrNull { it.id == masterId }?.to
    val group = if (to != null && entities.any { it.id == activeId && it.to == to }) entities.filter { it.to == to } else emptyList()
    if (to != null && group.isNotEmpty()) letGo(world, group.map { it.id }.sortedBy { it != masterId }, to, accountId)

    // The master and the driven entity wait for each other. Any other is where its ground says.
    for (alone in entities - group.toSet()) {
      if (alone.id == masterId || alone.id == activeId) continue

      played.lets(world, accountId, alone.id)
      letGo(world, listOf(alone.id), alone.to, accountId = null)
    }
  }

  /** @param accountId set when [ids] are a player in play, the master first */
  private fun letGo(world: World, ids: List<EntityId>, to: Int, accountId: Long?) {
    val images = try {
      ids.map { codec.encode(world, it) }
    } catch (e: EntityStaysException) {
      staying += ids
      LOG.warn { "Entities $ids stand on ground of node $to and cannot be given to it: ${e.message}" }
      return
    }
    val travellers = images.map { Traveller(it, standing.seenAcrossBorder(it.id).toLongArray()) }
    val chunk = standing.chunkAt(world.get(ids.first(), Position::class)!!.toVec3L())
    val session = accountId?.let { played.leave(it, ids.toSet(), gatewayOf(it)) }

    val saved = ids.filter { world.has(it, Persistent::class) }
    if (saved.isNotEmpty()) barrier.saveBeforeLeaving(world, saved)
    watchers.forEach { it.leaving(world, ids, to) }
    ids.forEach(world::evict)

    val entry = Leaving(HandoffOffer(travellers, chunk.x, chunk.y, session), to, isWritten = saved.isEmpty())
    leaving[ids.first()] = entry
    if (accountId != null) {
      // The session ends here before the other node hears of it, so no node thinks it has the player twice.
      entry.isBusy = true
      played.endHere(accountId).whenComplete { _, _ -> this.world.post { entry.isBusy = false } }
    }
  }

  private fun gatewayOf(accountId: Long): Int {
    return remote.gatewayOf(accountId)?.nodeId ?: self.nodeId
  }

  private fun carryOn(world: World, key: EntityId) {
    val entry = leaving[key] ?: return
    if (entry.tries >= MAX_TRIES) {
      comeBack(world, key)
      return
    }

    entry.tries++
    entry.isBusy = true
    if (entry.isWritten) offer(key, entry) else awaitWritten(entry)
  }

  /** The wait blocks, so it runs off the tick. */
  private fun awaitWritten(entry: Leaving) {
    CompletableFuture.supplyAsync { barrier.awaitWritten() }.whenComplete { isWritten, _ ->
      world.post {
        entry.isWritten = isWritten == true
        entry.isBusy = false
      }
    }
  }

  private fun offer(key: EntityId, entry: Leaving) {
    link.call(entry.to, LinkTopic.HANDOFF, entry.offer.encode()).whenComplete { answer, failure ->
      // An answer that cannot be read counts as none, so the offer is made again and not kept for ever.
      val read = if (failure == null) runCatching { HandoffAnswer.decode(answer) }.getOrNull() else null
      world.post { answered(this, key, read) }
    }
  }

  /** @param answer null when the call failed; the entities may live there all the same */
  private fun answered(world: World, key: EntityId, answer: HandoffAnswer?) {
    val entry = leaving[key] ?: return

    when (answer) {
      null -> entry.isBusy = false
      HandoffAnswer.Refused -> comeBack(world, key)
      is HandoffAnswer.Taken -> {
        leaving.remove(key)
        taken.increment()
        answer.unseen.forEach { (id, accountIds) -> tellItIsGone(id, accountIds) }
        entry.offer.session?.let { playsOn(it, entry.to) }
      }
    }
  }

  private fun playsOn(session: SessionImage, nodeId: Int) {
    val accountId = session.accountId
    if (session.gatewayNodeId != self.nodeId) {
      remote.gatewayOf(accountId)?.let { remote.disconnected(accountId, it) }
    } else if (sockets.isConnected(accountId)) {
      routes.route(accountId, nodeId, session.authorities)
    }
    moving.arrivedOn(accountId, nodeId)
  }

  private fun comeBack(world: World, key: EntityId) {
    val entry = leaving.remove(key) ?: return
    cameBack.increment()
    val session = entry.offer.session

    // Its ghost stands here: the other node took it and only the answer was lost.
    if (world.isGhost(key)) {
      session?.let { playsOn(it, entry.to) }
      return
    }

    LOG.warn { "Entities ${entry.offer.travellers.map { it.image.id }} come back: node ${entry.to} did not take them" }
    for (traveller in entry.offer.travellers) {
      codec.decode(world, traveller.image)
      // It stands on ground nobody here holds, so this node shows it to nobody until it is taken or walks back.
      tellItIsGone(traveller.image.id, traveller.viewers)
      if (session == null) played.joins(world, traveller.image.id)
    }
    if (session != null) {
      played.settle(world, session).whenComplete { _, _ ->
        moving.cameBack(session.accountId).forEach { inbound.received(session.accountId, Envelope.parseFrom(it)) }
      }
    }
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
