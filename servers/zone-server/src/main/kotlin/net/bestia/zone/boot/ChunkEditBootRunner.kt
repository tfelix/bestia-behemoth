package net.bestia.zone.boot

import net.bestia.zone.cluster.OwnedCells
import net.bestia.zone.cluster.WorldCells
import net.bestia.zone.geometry.CellSet
import net.bestia.zone.world.stream.ChunkEditJournal
import org.springframework.boot.CommandLineRunner
import org.springframework.core.annotation.Order
import org.springframework.stereotype.Component

/**
 * Puts the terrain players dug back. In the "things about the world" group, after the world is loaded
 * (`@Order(1)`) and before the tick starts or logins open.
 */
@Component
@Order(8)
class ChunkEditBootRunner(
  private val journal: ChunkEditJournal,
  private val ownedCells: OwnedCells,
  private val worldCells: WorldCells,
) : CommandLineRunner {

  override fun run(vararg args: String?) {
    when (val cells = ownedCells.current()) {
      CellSet.All -> journal.restoreAll()
      is CellSet.Of -> {
        cells.cells.forEach(::restoreCell)
        journal.restoreTallies()
      }
    }
  }

  private fun restoreCell(cell: Int) {
    val columns = worldCells.columnsOf(cell)
    journal.restore(journal.savedWithin(columns.xs, columns.ys))
  }
}
