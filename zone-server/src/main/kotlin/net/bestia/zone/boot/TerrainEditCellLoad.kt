package net.bestia.zone.boot

import net.bestia.zone.cluster.CellLoadStage
import net.bestia.zone.cluster.CellLoader
import net.bestia.zone.cluster.WorldCells
import net.bestia.zone.geometry.CellSet
import net.bestia.zone.persistence.Rehydration
import net.bestia.zone.world.stream.ChunkEditJournal
import org.springframework.stereotype.Component

/**
 * The terrain edits another node saved for cells this node takes over. A chunk this node has edits of its own
 * for is skipped by [ChunkEditJournal.adopt]: after an unload and a load on the same node that is the same edit.
 */
@Component
class TerrainEditCellLoad(
  private val journal: ChunkEditJournal,
  private val worldCells: WorldCells,
) : CellLoader {

  override val stage = CellLoadStage.TERRAIN

  override fun read(cells: CellSet): Rehydration {
    // A boot restores the whole world's edits by itself; while the world runs only single cells come in.
    require(cells is CellSet.Of) { "Terrain edits are taken in cell by cell while the world runs" }
    val saved = cells.cells.flatMap { cell ->
      val columns = worldCells.columnsOf(cell)
      journal.savedWithin(columns.xs, columns.ys)
    }

    return Rehydration { journal.adopt(saved) }
  }
}
