package net.bestia.zone.cluster.ghost

import net.bestia.zone.cluster.CellTable
import net.bestia.zone.cluster.WorldCells
import net.bestia.zone.cluster.link.LinkSelf
import net.bestia.zone.cluster.link.LinkTopic
import net.bestia.zone.cluster.link.NodeLink
import net.bestia.zone.ecs.core.World
import net.bestia.zone.geometry.UndividedGround
import net.bestia.zone.geometry.Vec3L
import net.bestia.zone.world.anchor.AnchorPositions
import net.bestia.zone.world.anchor.DistantAnchors
import org.springframework.stereotype.Component
import java.nio.ByteBuffer

/**
 * Tells the neighbours where this node's players stand, far beyond the ghost band, and keeps what they tell.
 * A den, the wildlife and the detail of an AI decide by "is a player near", and a player across a border is
 * as near as one on this side. On the tick, between the systems.
 */
@Component
class AnchorFeed(
  private val band: GhostBand,
  private val cells: CellTable,
  private val worldCells: WorldCells,
  private val self: LinkSelf,
  private val link: NodeLink,
  private val distant: DistantAnchors,
  private val now: () -> Long = System::nanoTime,
) {

  private class Sent(val payload: ByteArray, val atNanos: Long)

  private val sentTo = HashMap<Int, Sent>()
  private val heardAt = HashMap<Int, Long>()

  fun send(world: World) {
    if (!band.hasNeighbours()) {
      sentTo.clear()
      return
    }

    val byNode = HashMap<Int, MutableList<Vec3L>>()
    for (position in AnchorPositions.of(world)) {
      neighboursNear(position).forEach { byNode.getOrPut(it) { ArrayList() } += position }
    }
    // A node that was told of players and has none near it any more is told so, once.
    for (nodeId in byNode.keys + sentTo.keys) tell(nodeId, byNode[nodeId].orEmpty())
  }

  private fun neighboursNear(position: Vec3L): Set<Int> {
    val reach = UndividedGround.Ground(position.x.toDouble(), position.y.toDouble(), RANGE_METRES)

    return worldCells.touching(reach).mapNotNullTo(HashSet()) { cells.ownerOf(it) } - self.nodeId
  }

  private fun tell(nodeId: Int, positions: List<Vec3L>) {
    val payload = encode(positions)
    val before = sentTo[nodeId]
    val isNews = before == null || !before.payload.contentEquals(payload)
    if (!isNews && now() - before!!.atNanos < GhostFeed.REPEAT_NANOS) return

    // Not remembered when the link did not take it, so the next round sends it again.
    if (!link.send(nodeId, LinkTopic.ANCHOR_POSITIONS, payload)) return

    if (positions.isEmpty()) sentTo.remove(nodeId) else sentTo[nodeId] = Sent(payload, now())
  }

  fun heard(fromNodeId: Int, payload: ByteArray) {
    distant.replace(fromNodeId, decode(payload))
    heardAt[fromNodeId] = now()
  }

  /** A node that tells nothing any more may be gone, and its players with it. */
  fun dropTheSilent() {
    if (heardAt.isEmpty()) return

    val deadline = now() - GhostMirror.KEPT_NANOS
    heardAt.filterValues { it < deadline }.keys.toList().forEach(::forgetNode)
  }

  fun forgetNode(nodeId: Int) {
    heardAt.remove(nodeId)
    distant.forget(nodeId)
  }

  companion object {
    /** The widest range at which a den wakes for a player. */
    const val RANGE_METRES = 1024.0

    fun encode(positions: List<Vec3L>): ByteArray {
      val buffer = ByteBuffer.allocate(Int.SIZE_BYTES + positions.size * 3 * Long.SIZE_BYTES).putInt(positions.size)
      positions.forEach { buffer.putLong(it.x).putLong(it.y).putLong(it.z) }

      return buffer.array()
    }

    fun decode(payload: ByteArray): List<Vec3L> {
      val buffer = ByteBuffer.wrap(payload)

      return List(buffer.int) { Vec3L(buffer.long, buffer.long, buffer.long) }
    }
  }
}
