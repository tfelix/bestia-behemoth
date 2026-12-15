package net.bestia.zone.cluster

import io.github.oshai.kotlinlogging.KotlinLogging
import net.bestia.zone.geometry.UndividedGround
import org.springframework.stereotype.Component

/**
 * Sorts the cells into the groups that move between nodes as one. Two cells share a group when some
 * [UndividedGround] touches both, directly or over other cells. A group is named by its lowest cell.
 */
@Component
class MoveGroups(
  private val sources: List<UndividedGround>,
  private val worldCells: WorldCells,
  private val store: CellOwnerStore,
) {

  /**
   * Writes the groups as the world stands now. Ground that appears later, such as a new player town, joins
   * its cells at the next call.
   */
  fun refresh() {
    val changed = store.regroup(groupByCell())
    if (changed > 0) LOG.info { "$changed cells changed their move group" }
  }

  internal fun groupByCell(): IntArray {
    val groups = Merging(worldCells.count)
    for (ground in sources.flatMap { it.grounds() }) {
      val touched = worldCells.touching(ground)
      touched.forEach { groups.merge(touched.first(), it) }
    }

    return IntArray(worldCells.count) { groups.lowestOf(it) }
  }

  /** A union-find whose root is always the lowest cell of its group. */
  private class Merging(cellCount: Int) {
    private val parent = IntArray(cellCount) { it }

    fun lowestOf(cell: Int): Int {
      var root = cell
      while (parent[root] != root) root = parent[root]
      parent[cell] = root

      return root
    }

    fun merge(a: Int, b: Int) {
      val rootA = lowestOf(a)
      val rootB = lowestOf(b)
      parent[maxOf(rootA, rootB)] = minOf(rootA, rootB)
    }
  }

  private companion object {
    private val LOG = KotlinLogging.logger { }
  }
}
