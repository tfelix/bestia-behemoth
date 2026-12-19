package net.bestia.zone.worldevent.creature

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
 * here whether it lives and where it is. [EventOrders] reaches it there.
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

  private class OnTheWay(val seen: Seen, val untilNanos: Long)

  private val elsewhere = HashMap<Int, Map<EntityId, Seen>>()

  /** Handed to another node and not yet in that node's news. */
  private val onTheWay = HashMap<EntityId, OnTheWay>()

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

  /** False right after a start, until every connected node told its creatures: one of them may be asked for. */
  @Synchronized
  fun hasHeardEveryNode(): Boolean {
    return link?.connectedPeers().orEmpty().all { it.nodeId in elsewhere }
  }

  /** The node that simulates the creature, when it is not this one. */
  @Synchronized
  fun nodeOf(id: EntityId): Int? {
    return elsewhere.entries.firstOrNull { (_, there) -> id in there }?.key
  }

  @Synchronized
  override fun leaving(world: World, ids: List<EntityId>, toNodeId: Int) {
    for (id in ids) {
      val tag = world.get(id, EventCreature::class) ?: continue
      val at = world.get(id, Position::class)?.toVec3L() ?: continue
      onTheWay[id] = OnTheWay(Seen(tag.event, tag.subjectId, at), nanoTime() + ON_THE_WAY_NANOS)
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
    heard(from.nodeId, news)
  }

  @Synchronized
  internal fun heard(fromNodeId: Int, news: CreatureCensusNews) {
    val there = HashMap<EntityId, Seen>()
    news.ids.indices.forEach { i ->
      there[news.ids[i]] = Seen(news.events[i], news.subjectIds[i], Vec3L(news.x[i], news.y[i], news.z[i]))
    }
    elsewhere[fromNodeId] = there
    onTheWay.keys.removeAll(there.keys)
  }

  @Synchronized
  internal fun newsOf(world: World): CreatureCensusNews {
    val now = nanoTime()
    onTheWay.values.removeIf { now - it.untilNanos >= 0 }

    val ids = ArrayList<EntityId>()
    val tags = ArrayList<EventCreature>()
    val places = ArrayList<Vec3L>()
    world.query(EventCreature::class, Position::class).each { id ->
      ids += id
      tags += get<EventCreature>()
      places += get<Position>().toVec3L()
    }

    return CreatureCensusNews(
      ids = ids.toLongArray(),
      events = Array(tags.size) { tags[it].event },
      subjectIds = LongArray(tags.size) { tags[it].subjectId },
      x = LongArray(places.size) { places[it].x },
      y = LongArray(places.size) { places[it].y },
      z = LongArray(places.size) { places[it].z },
    )
  }

  private fun seenAway(id: EntityId): Seen? {
    val now = nanoTime()

    return onTheWay[id]?.takeIf { now - it.untilNanos < 0 }?.seen ?: elsewhere.values.firstNotNullOfOrNull { it[id] }
  }

  private fun away(): Map<EntityId, Seen> {
    val now = nanoTime()
    val all = HashMap<EntityId, Seen>()
    elsewhere.values.forEach(all::putAll)
    onTheWay.forEach { (id, asked) -> if (now - asked.untilNanos < 0) all[id] = asked.seen }

    return all
  }

  private companion object {
    const val ROUND_MILLIS = 1_000L

    /** Longer than a handoff with all its tries takes. */
    const val ON_THE_WAY_NANOS = 30_000_000_000L
  }
}
