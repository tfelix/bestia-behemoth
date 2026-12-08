package net.bestia.zone.cluster

import net.bestia.worldgen.core.WorldConfig
import net.bestia.zone.geometry.Vec3L
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals

class CellGridTest {

  private val wrapped = WorldConfig(seed = 1L, widthCells = 128, heightCells = 128, wrapX = true, wrapY = true)
  private val grid = CellGrid(wrapped)
  private val worldWidth = wrapped.widthMetres.toLong()

  @Test
  fun `a 128 km world has 64 by 64 cells`() {
    assertEquals(64, grid.cellsAcross)
    assertEquals(64, grid.cellsDown)
    assertEquals(4096, grid.cellCount)
  }

  @Test
  fun `two places 2 km apart lie in different cells`() {
    assertNotEquals(grid.cellOf(Vec3L(100, 100, 0)), grid.cellOf(Vec3L(2_100, 100, 0)))
    assertNotEquals(grid.cellOf(Vec3L(100, 100, 0)), grid.cellOf(Vec3L(100, 2_100, 0)))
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
}
