package net.bestia.worldgen.civ

import net.bestia.worldgen.vector.Polyline
import net.bestia.worldgen.vector.Vec2d

/**
 * Takes out of a street graph the streets nobody would have built.
 *
 * Three kinds. A handful of streets joined to nothing else: what a river or a slope left of a quarter, with no
 * way to reach it. A short street that ends blind: it leads nowhere and fronts a house or two. And the shorter of two
 * streets that leave one junction at a narrow angle: they run side by side with a sliver between them, where one
 * street would have served both sides. Neither can be prevented where streets are made, because both come from
 * what happened to a street afterwards - a river or the town's edge cut it, or a merged corner pulled it round.
 *
 * A road is never removed. The region decided it, and it ends blind only because it leaves the town.
 */
internal object StreetTidy {

  /**
   * @param blocked whether a street cannot go on over a point: water, or ground too steep. Null while bridges
   *   are still to be found, because a street down to the bank is what a bridge starts from.
   */
  fun tidied(graph: StreetGraph, roads: List<Polyline>, blocked: ((Vec2d) -> Boolean)? = null): StreetGraph {
    val alive = BooleanArray(graph.edges.size) { true }
    val onRoad = BooleanArray(graph.edges.size) { edge -> liesOnARoad(graph, edge, roads) }

    // Removing a street can leave another blind or bring two together, so it is repeated until nothing changes.
    repeat(MOST_PASSES) {
      val removed = removeBlindStubs(graph, alive, onRoad, blocked) or removeSharpForks(graph, alive, onRoad)
      if (!removed) return@repeat
    }
    removeIslands(graph, alive, onRoad)

    return StreetGraph(graph.nodes, graph.edges.filterIndexed { index, _ -> alive[index] })
  }

  private fun removeBlindStubs(
    graph: StreetGraph,
    alive: BooleanArray,
    onRoad: BooleanArray,
    blocked: ((Vec2d) -> Boolean)?
  ): Boolean {
    var removed = false
    for (node in graph.nodes.indices) {
      val leaving = graph.edgesAt(node).filter { alive[it] }
      if (leaving.size != 1) continue

      val street = streetFrom(graph, alive, node, leaving.single())
      val ahead = graph.nodes[node] - headingOf(graph, node, leaving.single()) * BLOCKED_AHEAD
      // A street that stops at the water with no bridge was laid to cross it. Open ground may hold a close.
      val shortest = if (blocked?.invoke(ahead) == true) SHORTEST_BLOCKED_STREET else SHORTEST_BLIND_STREET
      if (street.any { onRoad[it] } || lengthOf(graph, street) >= shortest) continue
      street.forEach { alive[it] = false }
      removed = true
    }
    return removed
  }

  /** Takes out every group of joined streets too short to be a part of town, unless a road runs through it. */
  private fun removeIslands(graph: StreetGraph, alive: BooleanArray, onRoad: BooleanArray) {
    val seen = BooleanArray(graph.nodes.size)

    for (start in graph.nodes.indices) {
      if (seen[start]) continue
      seen[start] = true

      val island = HashSet<Int>()
      val open = ArrayDeque(listOf(start))
      while (open.isNotEmpty()) {
        val node = open.removeFirst()
        for (edge in graph.edgesAt(node)) {
          if (!alive[edge] || !island.add(edge)) continue
          val other = graph.across(edge, node)
          if (seen[other]) continue
          seen[other] = true
          open.add(other)
        }
      }

      val stranded = island.none { onRoad[it] } && island.sumOf { graph.lengthOf(it) } < SMALLEST_ISLAND
      if (stranded) island.forEach { alive[it] = false }
    }
  }

  private fun removeSharpForks(graph: StreetGraph, alive: BooleanArray, onRoad: BooleanArray): Boolean {
    var removed = false
    for (node in graph.nodes.indices) {
      val leaving = graph.edgesAt(node).filter { alive[it] }
      if (leaving.size < 3) continue

      // One per junction and pass: taking a street out changes which of the rest are neighbours.
      val fork = sharpestFork(graph, node, leaving) ?: continue
      val streets = fork.toList().map { streetFrom(graph, alive, node, it) }
      val spare = streets.filter { street -> street.none { onRoad[it] } }.minByOrNull { lengthOf(graph, it) } ?: continue
      spare.forEach { alive[it] = false }
      removed = true
    }
    return removed
  }

  /** The two streets leaving [node] at the narrowest angle, if that angle is under [SHARPEST_FORK_COS]. */
  private fun sharpestFork(graph: StreetGraph, node: Int, leaving: List<Int>): Pair<Int, Int>? {
    var best: Pair<Int, Int>? = null
    var closest = SHARPEST_FORK_COS

    for (i in leaving.indices) {
      for (j in i + 1 until leaving.size) {
        val along = headingOf(graph, node, leaving[i]) dot headingOf(graph, node, leaving[j])
        if (along <= closest) continue
        closest = along
        best = leaving[i] to leaving[j]
      }
    }
    return best
  }

  private fun headingOf(graph: StreetGraph, from: Int, edge: Int): Vec2d {
    return (graph.nodes[graph.across(edge, from)] - graph.nodes[from]).normalized()
  }

  /** The edges of one street: from [node] along [first] to the next junction or blind end. */
  private fun streetFrom(graph: StreetGraph, alive: BooleanArray, node: Int, first: Int): List<Int> {
    val street = ArrayList<Int>()
    var at = node
    var edge = first

    while (street.size <= graph.edges.size) {
      street.add(edge)
      at = graph.across(edge, at)
      val onward = graph.edgesAt(at).filter { alive[it] && it != edge }
      if (onward.size != 1) break
      edge = onward.single()
    }
    return street
  }

  private fun lengthOf(graph: StreetGraph, street: List<Int>): Double {
    return street.sumOf { graph.lengthOf(it) }
  }

  private fun liesOnARoad(graph: StreetGraph, edge: Int, roads: List<Polyline>): Boolean {
    val a = graph.nodes[graph.edges[edge].a]
    val b = graph.nodes[graph.edges[edge].b]
    return roads.any { it.project(a).distance < ON_ROAD && it.project(b).distance < ON_ROAD }
  }

  /** A blind street shorter than this is removed. Metres: under it, it fronts fewer plots than its junction costs. */
  private const val SHORTEST_BLIND_STREET = 70.0

  /** Metres of joined street below which a group cut off from the rest is not kept. About three blocks' worth. */
  private const val SMALLEST_ISLAND = 500.0

  /** The same for a street that ends at water or a slope: it has no reason to be there at all. */
  private const val SHORTEST_BLOCKED_STREET = 170.0

  /** Metres past a blind end that are looked at for what stopped the street. */
  private const val BLOCKED_AHEAD = 30.0

  /** Cosine of the narrowest angle two streets may leave one junction at: 35 degrees. */
  private const val SHARPEST_FORK_COS = 0.82

  /** The same reach `StreetTraffic.onTheRoads` uses to know a road's own street. */
  private const val ON_ROAD = 1.5

  private const val MOST_PASSES = 12
}
