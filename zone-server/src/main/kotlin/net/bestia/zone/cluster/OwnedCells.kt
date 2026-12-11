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

  /** A node owns the whole world or nothing until cells are handed out between nodes. */
  fun current(): CellSet {
    return if (config.simulatesWorld) CellSet.All else NO_CELLS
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
