package net.bestia.zone.recap

import net.bestia.zone.cartography.coverage.Coverage
import net.bestia.zone.cartography.coverage.SurveyGrid
import net.bestia.zone.place.ecs.ProvinceService
import net.bestia.zone.world.WorldRecreatedEvent
import org.springframework.context.event.EventListener
import org.springframework.stereotype.Component

/** How many cells of the survey lattice each province has, and how many of them a survey covers. */
@Component
class ProvinceCells(private val provinces: ProvinceService) {

  @Volatile
  private var totals: IntArray? = null

  /** The provinces at least [CHARTED_SHARE] of which [coverage] covers. */
  fun chartedIn(coverage: Coverage): Set<Int> {
    val covered = IntArray(provinces.provinces.count)
    for (key in coverage.chartedBlockKeys()) {
      val left = (key shr 32).toInt() * Coverage.BLOCK_CELLS
      val bottom = key.toInt() * Coverage.BLOCK_CELLS
      for (cellY in bottom until bottom + Coverage.BLOCK_CELLS) {
        for (cellX in left until left + Coverage.BLOCK_CELLS) {
          if (!coverage.containsCell(cellX, cellY)) continue
          provinceOf(coverage.grid, cellX, cellY)?.let { covered[it]++ }
        }
      }
    }

    val all = totalsOn(coverage.grid)
    return covered.indices.filterTo(HashSet()) { all[it] > 0 && covered[it] >= all[it] * CHARTED_SHARE }
  }

  private fun totalsOn(grid: SurveyGrid): IntArray {
    totals?.let { return it }

    val counted = IntArray(provinces.provinces.count)
    for (cellY in 0 until grid.cellsDown) {
      for (cellX in 0 until grid.cellsAcross) {
        provinceOf(grid, cellX, cellY)?.let { counted[it]++ }
      }
    }
    totals = counted
    return counted
  }

  private fun provinceOf(grid: SurveyGrid, cellX: Int, cellY: Int): Int? {
    return provinces.provinceAt(grid.cellCentreX(cellX), grid.cellCentreY(cellY))?.index
  }

  @EventListener
  fun onWorldRecreated(event: WorldRecreatedEvent) {
    totals = null
  }

  private companion object {
    /** Not all of it: the last cells lie in lakes and on cliffs no theodolite stands near. */
    const val CHARTED_SHARE = 0.95
  }
}
