package net.bestia.zone.world.anchor

import net.bestia.zone.geometry.Vec3L
import org.springframework.stereotype.Component

/**
 * Where players of other nodes stand near this node's ground. Positions only: enough to wake a den or to
 * think at full detail, as for a player of this node. Empty on a node that is alone. Tick thread.
 */
@Component
class DistantAnchors {

  private val byNode = HashMap<Int, List<Vec3L>>()
  private var all: List<Vec3L> = emptyList()

  fun positions(): List<Vec3L> {
    return all
  }

  fun anyWithinHorizontal(x: Long, y: Long, radius: Long): Boolean {
    return all.any { (it.x - x) * (it.x - x) + (it.y - y) * (it.y - y) <= radius * radius }
  }

  /** What [nodeId] says now replaces what it said before. */
  fun replace(nodeId: Int, positions: List<Vec3L>) {
    if (positions.isEmpty()) byNode.remove(nodeId) else byNode[nodeId] = positions
    all = byNode.values.flatten()
  }

  fun forget(nodeId: Int) {
    replace(nodeId, emptyList())
  }
}
