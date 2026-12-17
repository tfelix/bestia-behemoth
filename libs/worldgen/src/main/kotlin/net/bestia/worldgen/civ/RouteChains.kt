package net.bestia.worldgen.civ

/**
 * The ways a set of routes makes once a stretch two of them share is counted once.
 *
 * Every route is searched on its own, so two that go the same way for a while come back as the same cells
 * twice. Laid as two roads they then swing apart, each on its own meander, and run side by side a few metres
 * from each other for kilometres. Nobody keeps up two roads where one will do: the ways run as one until one
 * of them has somewhere else to go, and leave each other at a junction.
 */
internal object RouteChains {

  /** One way between two junctions or ends, and the [routes] (by index) that travel it. */
  class Chain(val cells: IntArray, val routes: Set<Int>)

  fun of(routes: List<IntArray>): List<Chain> {
    val travellers = LinkedHashMap<Long, MutableSet<Int>>()
    val neighbours = LinkedHashMap<Int, ArrayList<Int>>()
    val ends = HashSet<Int>()

    for ((index, cells) in routes.withIndex()) {
      if (cells.size < 2) continue
      ends.add(cells.first())
      ends.add(cells.last())

      for (i in 0 until cells.size - 1) {
        val from = cells[i]
        val to = cells[i + 1]
        if (from == to) continue

        if (travellers.getOrPut(edge(from, to)) { LinkedHashSet() }.isEmpty()) {
          neighbours.getOrPut(from) { ArrayList() }.add(to)
          neighbours.getOrPut(to) { ArrayList() }.add(from)
        }
        travellers.getValue(edge(from, to)).add(index)
      }
    }

    val walked = HashSet<Long>()
    val out = ArrayList<Chain>()

    fun walk(start: Int, first: Int) {
      val cells = arrayListOf(start, first)
      val along = travellers.getValue(edge(start, first))
      walked.add(edge(start, first))

      // Until the next place a way begins, ends or forks. A ring of ways with no such place stops at itself.
      while (cells.last() !in ends && neighbours.getValue(cells.last()).size == 2) {
        val at = cells.last()
        val next = neighbours.getValue(at).first { it != cells[cells.size - 2] }
        if (!walked.add(edge(at, next))) break
        cells.add(next)
      }
      out.add(Chain(cells.toIntArray(), along))
    }

    // From the junctions and ends first, so every chain starts at one; what is left after that is rings.
    for (pass in 0..1) {
      for ((cell, around) in neighbours) {
        if (pass == 0 && cell !in ends && around.size == 2) continue
        for (next in around) {
          if (edge(cell, next) !in walked) walk(cell, next)
        }
      }
    }

    return out
  }

  private fun edge(a: Int, b: Int): Long {
    return (minOf(a, b).toLong() shl 32) or maxOf(a, b).toLong()
  }
}
