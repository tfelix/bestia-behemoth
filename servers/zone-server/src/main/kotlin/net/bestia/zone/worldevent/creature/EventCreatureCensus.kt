package net.bestia.zone.worldevent.creature

import net.bestia.zone.ai.core.state.Blackboard
import net.bestia.zone.ai.domain.bestia.BestiaDomain
import net.bestia.zone.ai.ecs.AiAgent
import net.bestia.zone.cluster.handoff.HandoffWatcher
import net.bestia.zone.cluster.link.LinkPeer
import net.bestia.zone.cluster.link.LinkReceiver
import net.bestia.zone.cluster.link.LinkTopic
import net.bestia.zone.cluster.link.NodeLink
import net.bestia.zone.ecs.codec.ValueCodec
import net.bestia.zone.util.EntityId
import net.bestia.zone.ecs.core.World
import net.bestia.zone.ecs.core.WorldView
import net.bestia.zone.entity.ecs.EventCreature
import net.bestia.zone.geometry.Vec3L
import net.bestia.zone.movement.ecs.Position
import org.springframework.scheduling.annotation.Scheduled
import org.springframework.stereotype.Component

/**
 * Where the creatures of world events and doom threats are, on any node. The node that directs the world raises
 * them in its own world. One that stands on another node's ground is handed to that node, so the director asks
 * here whether it lives, where it is, and to destroy it.
 *
 * A creature on a node that is away counts as alive: it is not killed, and an event must not pay for it.
 */
@Component
class EventCreatureCensus(
  private val link: NodeLink? = null,
  private val view: WorldView? = null,
  private val nanoTime: () -> Long = System::nanoTime,
) : LinkReceiver, HandoffWatcher {

  private class Seen(val event: String, val subjectId: Long, val at: Vec3L)

  private class Asked<T>(val what: T, val untilNanos: Long)

  private val elsewhere = HashMap<Int, Map<EntityId, Seen>>()

  /** Handed to another node and not yet in that node's news. */
  private val onTheWay = HashMap<EntityId, Asked<Seen>>()
  private val doomed = HashMap<EntityId, Asked<Unit>>()
  private val homes = HashMap<EntityId, Asked<Vec3L>>()

  override val topic = LinkTopic.EVENT_CREATURES

  @Synchronized
  fun isAlive(world: World, id: EntityId): Boolean {
    return world.isAlive(id) || seenAway(id) != null
  }

  @Synchronized
  fun positionOf(world: World, id: EntityId): Vec3L? {
    return world.get(id, Position::class)?.toVec3L() ?: seenAway(id)?.at
  }

  /** Every living creature of [event] about [subjectId], on any node. */
  @Synchronized
  fun of(world: World, event: String, subjectId: Long): List<EntityId> {
    val found = HashSet<EntityId>()
    world.query(EventCreature::class).each { id ->
      val tag = get<EventCreature>()
      if (tag.event == event && tag.subjectId == subjectId) found += id
    }
    away().forEach { (id, seen) -> if (seen.event == event && seen.subjectId == subjectId) found += id }

    return found.toList()
  }

  /** Here at once; on another node when that node hears of it. */
  @Synchronized
  fun destroy(world: World, id: EntityId) {
    if (isSimulatedHere(world, id)) {
      world.destroy(id)
    } else if (link != null) {
      doomed[id] = Asked(Unit, nanoTime() + ASK_NANOS)
    }
  }

  /** Makes [home] the place the creature returns to. */
  @Synchronized
  fun headFor(world: World, id: EntityId, home: Vec3L) {
    if (isSimulatedHere(world, id)) {
      world.get(id, AiAgent::class)?.memory?.set(BestiaDomain.HOME_POSITION, home, Blackboard.PERMANENT)
    } else if (link != null) {
      homes[id] = Asked(home, nanoTime() + ASK_NANOS)
    }
  }

  @Synchronized
  override fun leaving(world: World, ids: List<EntityId>, toNodeId: Int) {
    for (id in ids) {
      val tag = world.get(id, EventCreature::class) ?: continue
      val at = world.get(id, Position::class)?.toVec3L() ?: continue
      onTheWay[id] = Asked(Seen(tag.event, tag.subjectId, at), nanoTime() + ON_THE_WAY_NANOS)
    }
  }

  @Scheduled(fixedDelay = ROUND_MILLIS)
  fun round() {
    val peers = link?.connectedPeers().orEmpty()
    if (peers.isEmpty()) return

    view?.post {
      val payload = ValueCodec.encode(newsOf(this))
      peers.forEach { link?.send(it.nodeId, LinkTopic.EVENT_CREATURES, payload) }
    }
  }

  override fun receive(from: LinkPeer, payload: ByteArray) {
    val news = ValueCodec.decode(payload) as CreatureCensusNews
    view?.post { heard(this, from.nodeId, news) }
  }

  @Synchronized
  internal fun heard(world: World, fromNodeId: Int, news: CreatureCensusNews) {
    val there = HashMap<EntityId, Seen>()
    news.ids.indices.forEach { i ->
      there[news.ids[i]] = Seen(news.events[i], news.subjectIds[i], Vec3L(news.x[i], news.y[i], news.z[i]))
    }
    elsewhere[fromNodeId] = there
    onTheWay.keys.removeAll(there.keys)

    news.doomed.filter { isSimulatedHere(world, it) }.forEach(world::destroy)
    news.homeIds.indices
      .filter { isSimulatedHere(world, news.homeIds[it]) }
      .forEach { headFor(world, news.homeIds[it], Vec3L(news.homeX[it], news.homeY[it], news.homeZ[it])) }
  }

  @Synchronized
  internal fun newsOf(world: World): CreatureCensusNews {
    val now = nanoTime()
    onTheWay.values.removeIf { now - it.untilNanos >= 0 }
    doomed.entries.removeIf { (id, asked) -> now - asked.untilNanos >= 0 || destroyedHere(world, id) }
    homes.values.removeIf { now - it.untilNanos >= 0 }

    val ids = ArrayList<EntityId>()
    val tags = ArrayList<EventCreature>()
    val places = ArrayList<Vec3L>()
    world.query(EventCreature::class, Position::class).each { id ->
      ids += id
      tags += get<EventCreature>()
      places += get<Position>().toVec3L()
    }
    val homeIds = homes.keys.toList()

    return CreatureCensusNews(
      ids = ids.toLongArray(),
      events = Array(tags.size) { tags[it].event },
      subjectIds = LongArray(tags.size) { tags[it].subjectId },
      x = LongArray(places.size) { places[it].x },
      y = LongArray(places.size) { places[it].y },
      z = LongArray(places.size) { places[it].z },
      doomed = doomed.keys.toLongArray(),
      homeIds = homeIds.toLongArray(),
      homeX = LongArray(homeIds.size) { homes.getValue(homeIds[it]).what.x },
      homeY = LongArray(homeIds.size) { homes.getValue(homeIds[it]).what.y },
      homeZ = LongArray(homeIds.size) { homes.getValue(homeIds[it]).what.z },
    )
  }

  /** A doomed creature that came back onto this node's ground. */
  private fun destroyedHere(world: World, id: EntityId): Boolean {
    if (!isSimulatedHere(world, id)) return false
    world.destroy(id)

    return true
  }

  /** A ghost is a copy: what is done to it is overwritten by its node. */
  private fun isSimulatedHere(world: World, id: EntityId): Boolean {
    return world.isAlive(id) && !world.isGhost(id)
  }

  private fun seenAway(id: EntityId): Seen? {
    val now = nanoTime()

    return onTheWay[id]?.takeIf { now - it.untilNanos < 0 }?.what ?: elsewhere.values.firstNotNullOfOrNull { it[id] }
  }

  private fun away(): Map<EntityId, Seen> {
    val now = nanoTime()
    val all = HashMap<EntityId, Seen>()
    elsewhere.values.forEach(all::putAll)
    onTheWay.forEach { (id, asked) -> if (now - asked.untilNanos < 0) all[id] = asked.what }

    return all
  }

  private companion object {
    const val ROUND_MILLIS = 1_000L

    /** Longer than a handoff with all its tries takes. */
    const val ON_THE_WAY_NANOS = 30_000_000_000L

    /** How long a wish for a creature of another node is told again: it may be on its way between two nodes. */
    const val ASK_NANOS = 120_000_000_000L
  }
}
