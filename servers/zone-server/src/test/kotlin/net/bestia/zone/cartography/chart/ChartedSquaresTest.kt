package net.bestia.zone.cartography.chart

import net.bestia.worldgen.core.WorldConfig
import net.bestia.worldgen.core.WorldWrap
import net.bestia.worldgen.core.WorldWrap.Vec2
import net.bestia.zone.cartography.coverage.Coverage
import net.bestia.zone.cartography.coverage.SurveyGrid
import org.junit.jupiter.api.Test
import kotlin.math.abs
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ChartedSquaresTest {

  private val config = WorldConfig(seed = 1L, widthCells = 128, heightCells = 128)
  private val wrap = WorldWrap(config)
  private val coverage = Coverage(SurveyGrid(wrap))

  @Test
  fun `the squares hold every charted cell once`() {
    coverage.fillDisc(40_000.0, 40_000.0, 3_000.0)
    coverage.fillDisc(0.0, 127_900.0, 3_000.0)

    assertEquals(coverage.cellCount(), squares().all.sumOf { it.cells.toLong() })
  }

  @Test
  fun `the spot of a disc is its middle`() {
    coverage.fillDisc(40_500.0, 40_500.0, 4_000.0)

    val spot = spot()

    assertTrue(wrap.distance(spot.x, spot.y, 40_500.0, 40_500.0) < 1_000.0, "$spot")
  }

  @Test
  fun `the spot of a U is inside one of its arms, not between them`() {
    for (step in 0..20) {
      val along = 40_000.0 + step * 1_000.0
      coverage.fillDisc(40_000.0, along, ARM_HALF_WIDTH)
      coverage.fillDisc(60_000.0, along, ARM_HALF_WIDTH)
      coverage.fillDisc(along, 40_000.0, ARM_HALF_WIDTH)
    }
    assertFalse(coverage.contains(50_000.0, 47_000.0), "the average of this U is charted, so it proves nothing")

    val spot = spot()

    val room = ARM_HALF_WIDTH / 2
    for ((east, north) in listOf(0.0 to 0.0, room to 0.0, -room to 0.0, 0.0 to room, 0.0 to -room)) {
      assertTrue(coverage.contains(spot.x + east, spot.y + north), "$spot is at the edge of the U or outside it")
    }
  }

  @Test
  fun `the spot of ground on both sides of the seam is at the seam`() {
    coverage.fillDisc(0.0, 40_500.0, 4_000.0)

    val spot = spot()

    assertTrue(minOf(spot.x, config.widthMetres - spot.x) < 1_000.0 && abs(spot.y - 40_500.0) < 1_000.0, "$spot")
  }

  @Test
  fun `the spot is charted even where the middle of its square is a gap`() {
    for ((x, y) in listOf(40_100.0 to 40_100.0, 40_900.0 to 40_100.0, 40_100.0 to 40_900.0)) {
      coverage.fillDisc(x, y, SurveyGrid.CELL_METRES)
    }
    val middle = squares().all.single().middle
    assertFalse(coverage.contains(middle.x, middle.y), "the middle is charted, so this proves nothing")

    val spot = spot()

    assertTrue(coverage.contains(spot.x, spot.y), "$spot is uncharted")
  }

  @Test
  fun `a world charted from edge to edge has a spot`() {
    coverage.fillAll()

    val spot = spot()

    assertTrue(coverage.contains(spot.x, spot.y))
    assertTrue(abs(spot.y - config.heightMetres / 2) < 1_500.0, "$spot is not between the north and the south edge")
  }

  private fun spot(): Vec2 {
    val squares = squares()
    return squares.innermostSpot(squares.all)
  }

  private fun squares(): ChartedSquares {
    return ChartedSquares(coverage, wrap, squareMetres = 1_000.0)
  }

  private companion object {
    const val ARM_HALF_WIDTH = 2_500.0
  }
}
