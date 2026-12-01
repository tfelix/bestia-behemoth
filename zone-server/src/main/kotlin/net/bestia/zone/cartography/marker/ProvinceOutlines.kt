package net.bestia.zone.cartography.marker

import net.bestia.bus.contract.MapPoint

/**
 * The outlines of the provinces, traced along the edges of the cells they are made of. A province of several
 * pieces, or one with an enclave, has several rings. Cells of no province (open sea) are drawn around, not out.
 */
object ProvinceOutlines {

  /** [provinceOf] answers a cell's province, or a negative number for none. Rings run with the province on the left. */
  fun trace(widthCells: Int, heightCells: Int, cellMetres: Double, provinceOf: (Int, Int) -> Int): Map<Int, List<List<MapPoint>>> {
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

    return edges.mapValues { (_, next) -> ringsOf(next).map { ring -> ring.map { it.toPoint(cellMetres) } } }
  }

  /** Where two cells of one province touch only at a corner the walk may take either way; both close a ring. */
  private fun ringsOf(next: HashMap<Corner, ArrayDeque<Corner>>): List<List<Corner>> {
    val rings = ArrayList<List<Corner>>()
    while (next.isNotEmpty()) {
      val start = next.keys.first()
      val ring = ArrayList<Corner>()
      var at = start
      do {
        ring.add(at)
        at = takeSide(next, at) ?: break
      } while (at != start)
      rings.add(withoutStraightRuns(ring))
    }

    return rings.filter { it.size >= 3 }
  }

  private fun takeSide(next: HashMap<Corner, ArrayDeque<Corner>>, from: Corner): Corner? {
    val ends = next[from] ?: return null
    val end = ends.removeFirst()
    if (ends.isEmpty()) next.remove(from)

    return end
  }

  /** A straight border is one segment, not one per cell. */
  private fun withoutStraightRuns(ring: List<Corner>): List<Corner> {
    return ring.filterIndexed { i, corner ->
      val before = ring[(i - 1 + ring.size) % ring.size]
      val after = ring[(i + 1) % ring.size]
      (corner.x - before.x) * (after.y - corner.y) != (corner.y - before.y) * (after.x - corner.x)
    }
  }

  private data class Corner(val x: Int, val y: Int) {
    fun toPoint(cellMetres: Double): MapPoint {
      return MapPoint(x * cellMetres, y * cellMetres)
    }
  }
}
