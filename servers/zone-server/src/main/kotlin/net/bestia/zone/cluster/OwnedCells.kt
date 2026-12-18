package net.bestia.zone.cluster

import net.bestia.zone.geometry.CellSet
import net.bestia.zone.geometry.Vec3L
import org.springframework.stereotype.Component

/**
 * The cells this node simulates. Everything a node loads or raises at a place asks here, so there is one place
 * that decides what the node owns.
 */
@Component
class OwnedCells(
  private val worldCells: WorldCells,
  private val config: ClusterConfig = ClusterConfig(),
) {

  /** What the node believes until [take]: a node that shares its database with no other never hears more. */
  @Volatile
  private var cells: CellSet = if (config.simulatesWorld) CellSet.All else NO_CELLS

  fun current(): CellSet {
    return cells
  }

  /** False on a node that shares the world with other nodes. */
  fun ownsTheWholeWorld(): Boolean {
    return cells == CellSet.All
  }

  /** At boot, with the cells the cell table gives this node. */
  fun take(mine: Set<Int>, cellCount: Int) {
    // All of them as one word: the loaders then ask the database for everything instead of cell by cell.
    cells = if (mine.size == cellCount) CellSet.All else CellSet.Of(mine)
  }

  /** Whether this node simulates the ground at [position]. */
  fun owns(position: Vec3L): Boolean {
    return owns(position, current())
  }

  /** Whether this node simulates the chunk column, for state that is saved per column or per chunk. */
  fun ownsColumn(chunkX: Int, chunkY: Int): Boolean {
    return ownsColumn(chunkX, chunkY, current())
  }

  internal fun ownsColumn(chunkX: Int, chunkY: Int, cells: CellSet): Boolean {
    if (cells == CellSet.All) {
      return true
    }

    return worldCells.ofColumn(chunkX, chunkY) in cells
  }

  internal fun owns(position: Vec3L, cells: CellSet): Boolean {
    // Asked first: a node that owns everything need not know the grid, which exists only once the world is loaded.
    if (cells == CellSet.All) {
      return true
    }

    return worldCells.of(position) in cells
  }

  private companion object {
    val NO_CELLS = CellSet.Of(emptySet())
  }
}
