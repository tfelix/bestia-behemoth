package net.bestia.zone.cartography.chart

import io.mockk.every
import io.mockk.mockk
import net.bestia.worldgen.core.WorldWrap
import net.bestia.worldgen.place.PlaceRegions
import net.bestia.zone.cartography.coverage.Coverage
import net.bestia.zone.cartography.coverage.SurveyGrid
import net.bestia.zone.place.ecs.PlaceRegionService
import net.bestia.zone.world.GeneratedWorlds
import net.bestia.zone.world.ReadsLargeWorlds
import net.bestia.zone.world.WorldService
import org.junit.jupiter.api.Test
import kotlin.math.abs
import kotlin.math.sqrt
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertSame
import kotlin.test.assertTrue

@ReadsLargeWorlds
class ChartedRegionServiceTest {

  private val generated = GeneratedWorlds.of(42L)
  private val partition = PlaceRegions.of(generated.world)
  private val grid = SurveyGrid(WorldWrap(generated.config))
  private val width = generated.config.widthMetres

  private var coverage = Coverage(grid)
  private val charts = mockk<ChartService> { every { inventoryCoverage(any()) } answers { coverage } }
  private val worldService = mockk<WorldService> { every { config } returns this@ChartedRegionServiceTest.generated.config }
  private val places = mockk<PlaceRegionService> { every { regions } returns partition }
  private val ground = ChartedGround(charts)
  private val service = ChartedRegionService(worldService, ground, places)

  @Test
  fun `a master without charts knows no region`() {
    assertTrue(service.regions(MASTER).regions.isEmpty())
  }

  @Test
  fun `a region is told from its charted cells alone`() {
    chart(CENTRE, CENTRE, radiusMetres = 2_000.0)
    val charted = chartedCells()

    val regions = service.regions(MASTER).regions

    assertEquals(charted.map { (x, y) -> partition.indexAt(x, y) }.toSet(), regions.map { it.id }.toSet())
    for (region in regions) {
      val cells = charted.count { (x, y) -> partition.indexAt(x, y) == region.id }
      assertEquals(partition.regions[region.id].name, region.name)
      assertEquals(sqrt(cells.toDouble()) * SurveyGrid.CELL_METRES, region.spanMetres, 0.01)
      assertTrue(coverage.contains(region.x, region.y), "${region.name} is placed on uncharted ground")
      assertEquals(region.id, partition.indexAt(region.x, region.y), "${region.name} is placed in another region")
    }
  }

  @Test
  fun `with the whole world charted every region is placed inside itself`() {
    coverage = Coverage(grid).also { it.fillAll() }

    val regions = service.regions(MASTER).regions

    assertEquals(partition.count, regions.size)
    for (region in regions) assertEquals(region.id, partition.indexAt(region.x, region.y), region.name)
  }

  @Test
  fun `a region on both sides of the world's seam is placed at the seam`() {
    val y = (0 until 1_000).map { it * 200.0 + 2_000.0 }
      .first { partition.indexAt(EDGE, it) == partition.indexAt(width - EDGE, it) }
    chart(0.0, y, radiusMetres = 500.0)

    val region = service.regions(MASTER).regions.single { it.id == partition.indexAt(EDGE, y) }

    assertTrue(minOf(region.x, width - region.x) < 500.0, "${region.name} is placed at ${region.x} of $width")
    assertTrue(abs(region.y - y) < 500.0)
  }

  @Test
  fun `the answer is worked out once and its ETag moves only with the charts`() {
    chart(CENTRE, CENTRE, radiusMetres = 2_000.0)
    val first = service.regions(MASTER)
    assertSame(first, service.regions(MASTER))
    assertSame(first, service.regions(OTHER_MASTER), "the same charts were worked out twice")

    chart(CENTRE + 20_000.0, CENTRE, radiusMetres = 2_000.0)

    assertNotEquals(first.etag, service.regions(MASTER).etag)
  }

  private fun chart(x: Double, y: Double, radiusMetres: Double) {
    coverage = coverage.copy().also { it.fillDisc(x, y, radiusMetres) }
    ground.onChartsChanged(ChartsChangedEvent(this, MASTER))
  }

  private fun chartedCells(): List<Pair<Double, Double>> {
    val cells = (0 until grid.cellsDown).flatMap { row ->
      (0 until grid.cellsAcross).filter { coverage.containsCell(it, row) }.map { grid.cellCentreX(it) to grid.cellCentreY(row) }
    }
    assertTrue(cells.isNotEmpty())
    return cells
  }

  private companion object {
    const val MASTER = 7L
    const val OTHER_MASTER = 8L

    /** The middle of the world, far from its seams. */
    const val CENTRE = 128_000.0

    /** Inside the first and the last survey cell. */
    const val EDGE = 32.0
  }
}
