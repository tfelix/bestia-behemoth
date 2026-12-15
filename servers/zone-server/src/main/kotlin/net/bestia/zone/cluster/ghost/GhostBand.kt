package net.bestia.zone.cluster.ghost

import net.bestia.zone.cluster.CellGrid
import net.bestia.zone.cluster.CellTable
import net.bestia.zone.cluster.WorldCells
import net.bestia.zone.cluster.link.LinkSelf
import org.springframework.stereotype.Component

/**
 * The strip along a border in which a node's entities are copied to its neighbour. It is [WIDTH_CHUNKS] wide
 * on the side of the node that owns the entity.
 */
@Component
class GhostBand(
  private val cells: CellTable,
  private val worldCells: WorldCells,
  private val self: LinkSelf,
) {

  /** Whether any other node simulates a part of the world. Cheap, for a node that is alone. */
  fun hasNeighbours(): Boolean {
    return cells.owners().any { it != self.nodeId }
  }

  /** The other nodes that own ground within [WIDTH_CHUNKS] of the chunk column. Empty for most columns. */
  fun neighboursAt(chunkX: Int, chunkY: Int): Set<Int> {
    if (!isNearCellEdge(chunkX) && !isNearCellEdge(chunkY)) return emptySet()

    val neighbours = HashSet<Int>(2)
    for (dy in -WIDTH_CHUNKS..WIDTH_CHUNKS) {
      for (dx in -WIDTH_CHUNKS..WIDTH_CHUNKS) {
        val owner = cells.ownerOf(worldCells.ofColumn(chunkX + dx, chunkY + dy))
        if (owner != null && owner != self.nodeId) neighbours += owner
      }
    }

    return neighbours
  }

  private fun isNearCellEdge(chunk: Int): Boolean {
    val inCell = Math.floorMod(chunk, CellGrid.CELL_CHUNKS)

    return inCell < WIDTH_CHUNKS || inCell >= CellGrid.CELL_CHUNKS - WIDTH_CHUNKS
  }

  companion object {
    const val WIDTH_CHUNKS = 1
  }
}
