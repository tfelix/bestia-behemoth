package net.bestia.zone.cluster

import net.bestia.worldgen.core.WorldConfig
import net.bestia.zone.geometry.UndividedGround.Ground
import net.bestia.zone.geometry.Vec3L
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals

class CellGridTest {

  private val wrapped = WorldConfig(seed = 1L, widthCells = 128, heightCells = 128, wrapX = true, wrapY = true)
  private val grid = CellGrid(wrapped)
  private val worldWidth = wrapped.widthMetres.toLong()

  @Test
  fun `a 128 km world has 63 by 63 cells of 64 chunks, the last ones narrower`() {
    assertEquals(63, grid.cellsAcross)
    assertEquals(63, grid.cellsDown)
    assertEquals(0..63, grid.columnsOf(0).xs)
    assertEquals(62 * 64..3999, grid.columnsOf(62).xs)
  }

  @Test
  fun `every chunk column lies in the cell that lists it`() {
    for (cell in listOf(0, 1, 62, 63, grid.cellCount - 1)) {
      val columns = grid.columnsOf(cell)

      for (x in listOf(columns.xs.first, columns.xs.last)) {
        for (y in listOf(columns.ys.first, columns.ys.last)) {
          assertEquals(cell, grid.cellOfColumn(x, y), "column $x, $y")
        }
      }
    }
  }

  @Test
  fun `a place lies in the cell of its chunk`() {
    val chunk = wrapped.chunkSize.toLong()

    assertEquals(grid.cellOfColumn(63, 0), grid.cellOf(Vec3L(64 * chunk - 1, 5, 0)))
    assertEquals(grid.cellOfColumn(64, 0), grid.cellOf(Vec3L(64 * chunk, 5, 0)))
  }

  @Test
  fun `two places 2 km apart lie in different cells`() {
    assertNotEquals(grid.cellOf(Vec3L(100, 100, 0)), grid.cellOf(Vec3L(2_200, 100, 0)))
    assertNotEquals(grid.cellOf(Vec3L(100, 100, 0)), grid.cellOf(Vec3L(100, 2_200, 0)))
  }

  @Test
  fun `the same place spelled past the seam lies in the same cell`() {
    val place = grid.cellOf(Vec3L(100, 100, 0))

    assertEquals(place, grid.cellOf(Vec3L(100 + worldWidth, 100, 0)))
    assertEquals(place, grid.cellOf(Vec3L(100 - worldWidth, 100 - worldWidth, 0)))
  }

  @Test
  fun `a place past the edge of an axis that does not wrap belongs to the cell at that edge`() {
    val walled = CellGrid(wrapped.copy(wrapX = false, wrapY = false))

    assertEquals(walled.cellOf(Vec3L(worldWidth - 1, 100, 0)), walled.cellOf(Vec3L(worldWidth + 500, 100, 0)))
    assertEquals(walled.cellOf(Vec3L(0, 100, 0)), walled.cellOf(Vec3L(-500, 100, 0)))
  }

  @Test
  fun `ground inside one cell touches that cell only`() {
    assertEquals(setOf(0), grid.cellsTouching(Ground(1_000.0, 1_000.0, radius = 100.0)))
  }

  @Test
  fun `ground on a corner touches the four cells that meet there`() {
    val corner = 64 * wrapped.chunkExtent

    assertEquals(setOf(0, 1, 63, 64), grid.cellsTouching(Ground(corner, corner, radius = 100.0)))
  }

  @Test
  fun `ground on the world seam touches the cells of both sides`() {
    assertEquals(setOf(62, 0), grid.cellsTouching(Ground(0.0, 1_000.0, radius = 100.0)))
  }

  @Test
  fun `ground wider than a cell misses no cell in its middle`() {
    val touched = grid.cellsTouching(Ground(3_072.0, 3_072.0, radius = 3_000.0))

    assertEquals(setOf(0, 1, 2, 63, 64, 65, 126, 127, 128), touched)
  }

  @Test
  fun `a cell at the world seam has its neighbours on the other side, a cell at a wall has fewer`() {
    val across = grid.cellsAcross
    val lastRow = (grid.cellsDown - 1) * across

    assertEquals(setOf(1, across - 1, across, lastRow), grid.neighboursOf(0))
    assertEquals(setOf(1, across), CellGrid(wrapped.copy(wrapX = false, wrapY = false)).neighboursOf(0))
  }
}
