package net.bestia.zone.cluster.ghost

import net.bestia.zone.ecs.core.Ghost
import io.github.oshai.kotlinlogging.KotlinLogging
import net.bestia.zone.cluster.link.LinkTopic
import net.bestia.zone.cluster.link.NodeLink
import net.bestia.zone.ecs.codec.ComponentCodec
import net.bestia.zone.ecs.codec.EntityCodec
import net.bestia.zone.ecs.codec.NotMirrored
import net.bestia.zone.ecs.core.World
import net.bestia.zone.util.EntityId
import net.bestia.zone.world.stream.ChunkEntityVisibility
import org.springframework.stereotype.Component
import java.nio.ByteBuffer

/**
 * The owner's side: sends each neighbour node the entities that stand at its border, as they are now.
 *
 * An image goes out when it changed, and again every [REPEAT_NANOS] when it did not. The neighbour drops a
 * ghost it hears nothing of, so a lost message or a neighbour that restarted needs no repair of its own.
 */
@Component
class GhostFeed(
  private val band: GhostBand,
  private val residents: List<BorderResidents>,
  private val afar: List<ShownAfar>,
  private val codec: EntityCodec,
  private val standing: ChunkEntityVisibility,
  private val link: NodeLink,
  private val now: () -> Long = System::nanoTime,
) {

  private class Sent(val image: ByteBuffer, val atNanos: Long)

  /** Per neighbour, what it was last told of each entity. */
  private val sentTo = HashMap<Int, HashMap<EntityId, Sent>>()

  /** On the tick, outside the systems: it reads every component of an entity. */
  fun send(world: World) {
    val atBorder = HashMap<Int, HashSet<EntityId>>()
    afar.forEach { source -> source.each(world) { id, nodeId -> show(world, id, setOf(nodeId), atBorder) } }
    for (source in if (band.hasNeighbours()) residents else emptyList()) {
      source.each(world) { id, at ->
        val chunk = standing.chunkAt(at)
        val neighbours = band.neighboursAt(chunk.x, chunk.y)
        if (neighbours.isNotEmpty()) show(world, id, neighbours, atBorder)
      }
    }

    showThePinned(world, atBorder)
    tellWhoLeft(atBorder)
  }

  /**
   * Shows the entity to the node at once and keeps showing it for [PINNED_NANOS], wherever it stands. For an
   * entity that acted on an entity of that node: the node has to know who it was, for as long as it remembers
   * the act.
   */
  fun showNow(world: World, nodeId: Int, id: EntityId) {
    pinned.getOrPut(nodeId) { HashMap() }[id] = now() + PINNED_NANOS

    if (isOwn(world, id)) show(world, id, setOf(nodeId), shown = null)
  }

  private fun showThePinned(world: World, shown: HashMap<Int, HashSet<EntityId>>) {
    for ((nodeId, ids) in pinned) {
      ids.entries.removeIf { (id, until) -> until < now() || !isOwn(world, id) }
      ids.keys.forEach { show(world, it, setOf(nodeId), shown) }
    }
    pinned.values.removeIf { it.isEmpty() }
  }

  private fun isOwn(world: World, id: EntityId): Boolean {
    return world.isAlive(id) && !world.isGhost(id)
  }

  /** Per node, the entities it is shown away from the border, and until when. */
  private val pinned = HashMap<Int, HashMap<EntityId, Long>>()

  /** @param shown takes what each node was shown this round; null outside a round */
  private fun show(world: World, id: EntityId, nodeIds: Set<Int>, shown: HashMap<Int, HashSet<EntityId>>?) {
    val payload = encodedImageOf(world, id) ?: return
    val image = ByteBuffer.wrap(payload)

    for (nodeId in nodeIds) {
      shown?.getOrPut(nodeId) { HashSet() }?.add(id)

      val sent = sentTo.getOrPut(nodeId) { HashMap() }
      val last = sent[id]
      val isNews = last == null || last.image != image || now() - last.atNanos >= REPEAT_NANOS
      // Not recorded when it did not leave: the next round sends it again.
      if (isNews && link.send(nodeId, LinkTopic.GHOST_IMAGE, payload)) sent[id] = Sent(image, now())
    }
  }

  /** The entity as a neighbour would be shown it now, also when it is a copy itself. Null when it cannot be copied. */
  fun encodedImageOf(world: World, id: EntityId): ByteArray? {
    return imageOf(world, id)?.encode()
  }

  private fun imageOf(world: World, id: EntityId): GhostImage? {
    val components = world.componentsOf(id)
      .filter { it !is Ghost }
      .filter { codec.isCarriedAsItIs(it.javaClass) && !it.javaClass.isAnnotationPresent(NotMirrored::class.java) }
      // The world lists them in no fixed order, and the bytes are compared with the last ones sent.
      .sortedBy { it.javaClass.name }

    return try {
      GhostImage(id, components.map(ComponentCodec::encode))
    } catch (e: RuntimeException) {
      if (unreadable.add(id)) LOG.warn(e) { "Entity $id cannot be copied to a neighbour node; nothing there will see it" }
      null
    }
  }

  private val unreadable = HashSet<EntityId>()

  private fun tellWhoLeft(atBorder: Map<Int, Set<EntityId>>) {
    for ((nodeId, sent) in sentTo) {
      val still = atBorder[nodeId].orEmpty()
      val left = sent.keys.filterNot { it in still }
      for (id in left) {
        // A neighbour that misses this drops the ghost when no image follows.
        link.send(nodeId, LinkTopic.GHOST_GONE, ByteBuffer.allocate(Long.SIZE_BYTES).putLong(id).array())
        sent.remove(id)
      }
    }
  }

  companion object {
    private val LOG = KotlinLogging.logger { }

    /** How often an unchanged entity is sent again. [GhostMirror] keeps a ghost three times as long. */
    const val REPEAT_NANOS = 1_000_000_000L

    /** As long as a hit is remembered on its target, see `TakenDamage`. */
    const val PINNED_NANOS = 300 * REPEAT_NANOS
  }
}
