package net.bestia.zone.worldevent.creature

import io.github.oshai.kotlinlogging.KotlinLogging
import net.bestia.zone.ai.core.state.Blackboard
import net.bestia.zone.ai.domain.bestia.BestiaDomain
import net.bestia.zone.ai.ecs.AiAgent
import net.bestia.zone.cluster.field.OwnGround
import net.bestia.zone.cluster.link.LinkPeer
import net.bestia.zone.cluster.link.LinkResponder
import net.bestia.zone.cluster.link.LinkTopic
import net.bestia.zone.cluster.link.NodeLink
import net.bestia.zone.ecs.codec.ValueCodec
import net.bestia.zone.ecs.core.World
import net.bestia.zone.ecs.core.WorldView
import net.bestia.zone.geometry.Vec3L
import net.bestia.zone.util.EntityId
import org.springframework.scheduling.annotation.Scheduled
import org.springframework.stereotype.Component
import java.util.concurrent.CompletableFuture
import java.util.concurrent.atomic.AtomicLong

/**
 * Does something with an event creature, or on a piece of ground, on whichever node simulates it. The node that
 * directs the world decides for the whole world, but it can change only its own.
 *
 * Here it happens at once. For another node the order is sent until that node says it is done, for [GIVE_UP_NANOS]:
 * a creature may be on its way between two nodes. The receiver remembers what it did, so nothing is done twice.
 */
@Component
class EventOrders(
  handlers: List<EventOrderHandler<*>> = emptyList(),
  private val census: EventCreatureCensus = EventCreatureCensus(),
  private val link: NodeLink? = null,
  private val view: WorldView? = null,
  private val ground: OwnGround? = null,
  private val nanoTime: () -> Long = System::nanoTime,
) : LinkResponder {

  private class Destroy

  private class HeadFor(val home: Vec3L, val wanderVoxels: Long?)

  /** @property creature 0 for an order about ground */
  private class Letter(val number: Long, val creature: EntityId, val order: Any)

  private class Waiting(val letter: Letter, val at: Vec3L?, val untilNanos: Long) {
    var isSent = false
  }

  private val handlers = handlers.associateBy { it.takes }
  private val numbers = AtomicLong(nanoTime())
  private val waiting = ArrayList<Waiting>()

  /** Orders of other nodes carried out here, the oldest first. */
  private val done = LinkedHashSet<Pair<Int, Long>>()

  override val topic = LinkTopic.EVENT_ORDER

  fun destroy(world: World, creature: EntityId) {
    toCreature(world, creature, Destroy())
  }

  /** Makes [home] the place the creature returns to and wanders around. */
  fun headFor(world: World, creature: EntityId, home: Vec3L, wanderVoxels: Long? = null) {
    toCreature(world, creature, HeadFor(home, wanderVoxels))
  }

  @Synchronized
  fun toCreature(world: World, creature: EntityId, order: Any) {
    if (isSimulatedHere(world, creature)) {
      carryOut(world, creature, order)
    } else if (link != null) {
      waiting += Waiting(Letter(numbers.incrementAndGet(), creature, order), at = null, nanoTime() + GIVE_UP_NANOS)
    }
  }

  /** For the node that simulates [at]. */
  @Synchronized
  fun toGround(world: World, at: Vec3L, order: Any) {
    if (ground == null || link == null || ground.has(at)) {
      carryOut(world, null, order)
    } else {
      waiting += Waiting(Letter(numbers.incrementAndGet(), NO_CREATURE, order), at, nanoTime() + GIVE_UP_NANOS)
    }
  }

  @Scheduled(fixedDelay = ROUND_MILLIS)
  fun round() {
    if (synchronized(this) { waiting.isEmpty() }) return

    view?.post { send(this) }
  }

  @Synchronized
  internal fun send(world: World) {
    val now = nanoTime()
    waiting.removeIf { order ->
      val gaveUp = now - order.untilNanos >= 0
      if (gaveUp) LOG.warn { "No node took the order ${order.letter.order::class.simpleName} in time" }
      gaveUp || carriedOutHere(world, order)
    }
    waiting.filterNot { it.isSent }.forEach { order ->
      val node = order.at?.let { ground?.ownerOf(it) } ?: census.nodeOf(order.letter.creature) ?: return@forEach
      order.isSent = true
      link!!.call(node, LinkTopic.EVENT_ORDER, ValueCodec.encode(order.letter)).whenComplete { answer, _ ->
        answered(order, isDone = answer?.contentEquals(DONE) == true)
      }
    }
  }

  @Synchronized
  private fun answered(order: Waiting, isDone: Boolean) {
    order.isSent = false
    if (isDone) waiting -= order
  }

  /** The creature came onto this node's ground, or the ground became this node's. */
  private fun carriedOutHere(world: World, order: Waiting): Boolean {
    if (order.isSent) return false
    val isHere = order.at?.let { ground?.has(it) } ?: isSimulatedHere(world, order.letter.creature)
    if (isHere) carryOut(world, order.letter.creature.takeIf { it != NO_CREATURE }, order.letter.order)

    return isHere
  }

  override fun answer(from: LinkPeer, payload: ByteArray): CompletableFuture<ByteArray> {
    val letter = ValueCodec.decode(payload) as Letter
    val answer = CompletableFuture<ByteArray>()
    val world = view ?: return CompletableFuture.completedFuture(NOT_HERE)
    world.post {
      try {
        answer.complete(received(this, from.nodeId, letter))
      } catch (e: Exception) {
        answer.completeExceptionally(e)
      }
    }

    return answer
  }

  @Synchronized
  private fun received(world: World, fromNodeId: Int, letter: Letter): ByteArray {
    val key = fromNodeId to letter.number
    if (key in done) return DONE
    if (letter.creature != NO_CREATURE && !isSimulatedHere(world, letter.creature)) return NOT_HERE

    // Remembered first: an order that fails is not tried again, it may have done half its work.
    done += key
    if (done.size > REMEMBERED) done.remove(done.first())
    carryOut(world, letter.creature.takeIf { it != NO_CREATURE }, letter.order)

    return DONE
  }

  private fun carryOut(world: World, creature: EntityId?, order: Any) {
    when (order) {
      is Destroy -> world.destroy(creature!!)
      is HeadFor -> world.get(creature!!, AiAgent::class)?.memory?.let { memory ->
        memory.set(BestiaDomain.HOME_POSITION, order.home, Blackboard.PERMANENT)
        order.wanderVoxels?.let { memory.set(BestiaDomain.WANDER_RADIUS, it, Blackboard.PERMANENT) }
      }
      else -> handlerOf(order).carryOut(world, creature, order)
    }
  }

  @Suppress("UNCHECKED_CAST")
  private fun handlerOf(order: Any): EventOrderHandler<Any> {
    return checkNotNull(handlers[order::class]) { "No handler for the order ${order::class.simpleName}" } as EventOrderHandler<Any>
  }

  /** A ghost is a copy: what is done to it is overwritten by its node. */
  private fun isSimulatedHere(world: World, id: EntityId): Boolean {
    return world.isAlive(id) && !world.isGhost(id)
  }

  private companion object {
    val LOG = KotlinLogging.logger { }

    const val ROUND_MILLIS = 1_000L
    const val GIVE_UP_NANOS = 120_000_000_000L
    const val REMEMBERED = 4_096
    const val NO_CREATURE = 0L

    val DONE = byteArrayOf(1)
    val NOT_HERE = byteArrayOf(0)
  }
}
