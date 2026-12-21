package net.bestia.zone.cartography.marker

import net.bestia.bus.contract.MapPoint
import net.bestia.bus.contract.MapShape

/**
 * The outlines of the provinces, traced along the edges of the cells they are made of. A province of several
 * pieces, or one with an enclave, has several rings. Cells of no province (open sea) are drawn around, not out.
 *
 * Each ring pins the corners where its border changes neighbour, so the two provinces on either side of a
 * stretch of border simplify it to the same line. A ring that never changes neighbour pins its lowest corner,
 * which the ring on the other side pins too.
 */
object ProvinceOutlines {

  /** [provinceOf] answers a cell's province, or a negative number for none. Rings run with the province on the left. */
  fun trace(widthCells: Int, heightCells: Int, cellMetres: Double, provinceOf: (Int, Int) -> Int): Map<Int, List<MapShape.Polygon>> {
    val edges = HashMap<Int, HashMap<Corner, ArrayDeque<Corner>>>()
    fun ownerAt(x: Int, y: Int): Int {
      return if (x in 0 until widthCells && y in 0 until heightCells) provinceOf(x, y) else -1
    }

    for (y in 0 until heightCells) {
      for (x in 0 until widthCells) {
        val province = ownerAt(x, y)
        if (province < 0) continue

        val from = edges.getOrPut(province) { HashMap() }
        fun side(start: Corner, end: Corner) {
          from.getOrPut(start) { ArrayDeque() }.add(end)
        }
        // Counter-clockwise around the cell, each side only where the neighbour is another province.
        if (ownerAt(x, y - 1) != province) side(Corner(x, y), Corner(x + 1, y))
        if (ownerAt(x + 1, y) != province) side(Corner(x + 1, y), Corner(x + 1, y + 1))
        if (ownerAt(x, y + 1) != province) side(Corner(x + 1, y + 1), Corner(x, y + 1))
        if (ownerAt(x - 1, y) != province) side(Corner(x, y + 1), Corner(x, y))
      }
    }

    /** Three owners meet here, or one owner's cells touch only at this corner. */
    fun isJunction(corner: Corner): Boolean {
      val sw = ownerAt(corner.x - 1, corner.y - 1)
      val se = ownerAt(corner.x, corner.y - 1)
      val nw = ownerAt(corner.x - 1, corner.y)
      val ne = ownerAt(corner.x, corner.y)
      return setOf(sw, se, nw, ne).size >= 3 || (sw == ne && se == nw && sw != se)
    }

    return edges.mapValues { (_, next) ->
      ringsOf(next, ::isJunction).map { ring ->
        val pinned = ring.indices.filter { isJunction(ring[it]) }.ifEmpty { listOf(ring.indices.minBy { ring[it] }) }
        MapShape.Polygon(ring.map { it.toPoint(cellMetres) }, pinned)
      }
    }
  }

  /** Where two cells of one province touch only at a corner the walk may take either way; both close a ring. */
  private fun ringsOf(next: HashMap<Corner, ArrayDeque<Corner>>, isJunction: (Corner) -> Boolean): List<List<Corner>> {
    val rings = ArrayList<List<Corner>>()
    while (next.isNotEmpty()) {
      val start = next.keys.first()
      val ring = ArrayList<Corner>()
      var at = start
      do {
        ring.add(at)
        at = takeSide(next, at) ?: break
      } while (at != start)
      rings.add(withoutStraightRuns(ring, isJunction))
    }

    return rings.filter { it.size >= 3 }
  }

  private fun takeSide(next: HashMap<Corner, ArrayDeque<Corner>>, from: Corner): Corner? {
    val ends = next[from] ?: return null
    val end = ends.removeFirst()
    if (ends.isEmpty()) next.remove(from)

    return end
  }

  /** A straight border is one segment, not one per cell; a junction on it stays, the other side needs it. */
  private fun withoutStraightRuns(ring: List<Corner>, isJunction: (Corner) -> Boolean): List<Corner> {
    return ring.filterIndexed { i, corner ->
      if (isJunction(corner)) return@filterIndexed true
      val before = ring[(i - 1 + ring.size) % ring.size]
      val after = ring[(i + 1) % ring.size]
      (corner.x - before.x) * (after.y - corner.y) != (corner.y - before.y) * (after.x - corner.x)
    }
  }

  private data class Corner(val x: Int, val y: Int) : Comparable<Corner> {
    override fun compareTo(other: Corner): Int {
      return compareValuesBy(this, other, { it.y }, { it.x })
    }

    fun toPoint(cellMetres: Double): MapPoint {
      return MapPoint(x * cellMetres, y * cellMetres)
    }
  }
}
