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

  @Test
  fun `two provinces draw their shared border on the same line after simplification`() {
    // A ragged border between 0 and 1, with 2 cutting in from the north so the border has a junction.
    val grid = listOf(
      listOf(0, 0, 0, 1, 1, 1),
      listOf(0, 0, 1, 1, 1, 1),
      listOf(0, 0, 0, 0, 1, 1),
      listOf(0, 0, 0, 1, 1, 1),
      listOf(0, 0, 1, 1, 1, 1),
      listOf(0, 2, 2, 2, 1, 1),
    )

    val outlines = ProvinceOutlines.trace(6, 6, CELL) { x, y -> grid[y][x] }

    for (tolerance in listOf(0.0, 0.75 * CELL, 1.5 * CELL, 4.0 * CELL)) {
      val segments = outlines.mapValues { (_, rings) -> rings.flatMap { segmentsOf(it.simplified(tolerance).points) } }
      fun shared(a: Int, b: Int) = segments.getValue(a).filter { (from, to) -> (to to from) in segments.getValue(b) }

      // Every stretch one province draws inside the map is drawn backwards by the other, nothing alongside it.
      for (a in 0..2) {
        val inner = segments.getValue(a).filter { (from, to) -> !onEdge(from, to) }
        val others = (0..2).filter { it != a }
        assertEquals(inner.toSet(), others.flatMap { shared(a, it) }.toSet(), "province $a at tolerance $tolerance")
      }
    }
  }

  @Test
  fun `an enclave and the province around it pin the same corner`() {
    val grid = listOf(listOf(0, 0, 0, 0), listOf(0, 1, 1, 0), listOf(0, 1, 0, 0), listOf(0, 0, 0, 0))

    val outlines = ProvinceOutlines.trace(4, 4, CELL) { x, y -> grid[y][x] }

    val enclave = outlines.getValue(1).single()
    val hole = outlines.getValue(0).single { ring -> ring.points.none { it.east == 0.0 } }
    assertEquals(enclave.pinned.map { enclave.points[it] }, hole.pinned.map { hole.points[it] })
  }

  private fun segmentsOf(ring: List<MapPoint>): List<Pair<MapPoint, MapPoint>> {
    return ring.indices.map { ring[it] to ring[(it + 1) % ring.size] }
  }

  /** Drawn against the sea beyond the map; simplified, it may cut a map corner diagonally. */
  private fun onEdge(from: MapPoint, to: MapPoint): Boolean {
    fun edge(point: MapPoint) = point.east == 0.0 || point.east == 6 * CELL || point.north == 0.0 || point.north == 6 * CELL
    return edge(from) && edge(to)
  }

  private fun trace(rowsFromSouth: List<List<Int>>): Map<Int, List<List<MapPoint>>> {
    return ProvinceOutlines.trace(rowsFromSouth[0].size, rowsFromSouth.size, CELL) { x, y -> rowsFromSouth[y][x] }
      .mapValues { (_, rings) -> rings.map { it.points } }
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
