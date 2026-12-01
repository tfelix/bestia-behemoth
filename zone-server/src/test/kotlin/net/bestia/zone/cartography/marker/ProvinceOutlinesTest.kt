package net.bestia.zone.cartography.marker

import net.bestia.bus.contract.MapPoint
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals

class ProvinceOutlinesTest {

  @Test
  fun `a province is one ring around its cells, corners only`() {
    // 0 0 1
    // 0 0 1   (row 0 at the bottom)
    val grid = listOf(listOf(0, 0, 1), listOf(0, 0, 1))

    val outlines = trace(grid)

    assertEquals(listOf(points(0 to 0, 2 to 0, 2 to 2, 0 to 2)), outlines.getValue(0).map(::sorted))
    assertEquals(listOf(points(2 to 0, 3 to 0, 3 to 2, 2 to 2)), outlines.getValue(1).map(::sorted))
  }

  @Test
  fun `a province of two pieces has two rings, and the sea none`() {
    val grid = listOf(listOf(0, -1, 0))

    val outlines = trace(grid)

    assertEquals(2, outlines.getValue(0).size)
    assertEquals(setOf(0), outlines.keys)
  }

  @Test
  fun `cells that touch only at a corner lose no side`() {
    // 1 0
    // 0 1
    val grid = listOf(listOf(0, 1), listOf(1, 0))

    val outlines = trace(grid)

    // Two squares, as two rings or as one figure eight through the shared corner.
    assertEquals(8, outlines.getValue(0).sumOf { it.size })
    assertEquals(8, outlines.getValue(1).sumOf { it.size })
  }

  private fun trace(rowsFromSouth: List<List<Int>>): Map<Int, List<List<MapPoint>>> {
    return ProvinceOutlines.trace(rowsFromSouth[0].size, rowsFromSouth.size, CELL) { x, y -> rowsFromSouth[y][x] }
  }

  /** A ring may start at any corner; sorted, two rings of the same corners compare equal. */
  private fun sorted(ring: List<MapPoint>): List<MapPoint> {
    return ring.sortedWith(compareBy({ it.north }, { it.east }))
  }

  private fun points(vararg corners: Pair<Int, Int>): List<MapPoint> {
    return sorted(corners.map { (x, y) -> MapPoint(x * CELL, y * CELL) })
  }

  private companion object {
    const val CELL = 1000.0
  }
}
