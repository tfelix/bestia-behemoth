package net.bestia.worldgen.civ

import net.bestia.worldgen.vector.Polyline
import net.bestia.worldgen.vector.Vec2d

/**
 * The small open places where a town's big streets meet.
 *
 * Three wide streets that meet in a point are a drawing of a junction. Where they really met, the corner houses
 * stood back, carts turned, somebody set up a well or a stall, and the junction became a place. It is also what
 * lets streets arrive at their own angles without looking forced into one point.
 *
 * A place is paved street: a short and very wide one, so the ground tier and every map get it for nothing.
 */
internal object TownPlaces {

  /** One place: its middle, the way its longer side runs, and how far its paving reaches. */
  class Place(val centre: Vec2d, val bearing: Vec2d, val radius: Double) {

    /** The place as the line of a street [radius] to either side. */
    fun line(): Polyline {
      return Polyline(listOf(centre - bearing * radius, centre, centre + bearing * radius))
    }

    fun crowds(building: Building): Boolean {
      val room = radius + maxOf(building.halfLength, building.halfWidth) + CLEAR_OF_HOUSES
      return building.centre.distanceTo(centre) < room
    }
  }

  fun of(graph: StreetGraph, frame: TownFrame, roll: (Long, Long) -> Double): List<Place> {
    val out = ArrayList<Place>()

    val junctions = graph.nodes.indices
      .filter { weightOf(graph, it) >= BIG_JUNCTION }
      // The busiest first, so where two are near each other the place goes to the one that earns it.
      .sortedWith(compareByDescending<Int> { weightOf(graph, it) }.thenBy { it })

    for (node in junctions) {
      val at = graph.nodes[node]
      // The market is the town's place already, and a bridgehead is no ground to pave wide.
      if (at.distanceTo(frame.centre) < CLEAR_OF_MARKET) continue
      if (!frame.encloses(at) || !frame.buildable(at)) continue
      if (out.any { it.centre.distanceTo(at) < LEAST_APART }) continue

      val key = Math.round(at.x * 10.0) * 73_856_093L xor Math.round(at.y * 10.0) * 19_349_663L
      val radius = SMALLEST + roll(key, SIZE_SALT) * (LARGEST - SMALLEST)
      out.add(Place(at, widestArm(graph, node), radius))
    }

    return out
  }

  /** How much street meets at [node]: every arm counts, a wide one for more. A plain crossing of lanes is 3. */
  private fun weightOf(graph: StreetGraph, node: Int): Int {
    val arms = graph.edgesAt(node)
    if (arms.size < 3) return 0
    return arms.sumOf { (LANE_RANK - graph.edges[it].rank).coerceAtLeast(1) }
  }

  private fun widestArm(graph: StreetGraph, node: Int): Vec2d {
    val arm = graph.edgesAt(node).minBy { graph.edges[it].rank }
    return (graph.nodes[graph.across(arm, node)] - graph.nodes[node]).normalized()
  }

  /** Weight from which a junction is a big one: three arms of which two are more than lanes, or four arms. */
  private const val BIG_JUNCTION = 6

  /** The rank whose street adds least to a junction. */
  private const val LANE_RANK = 3

  /** How far a place's paving reaches from its middle. Metres. */
  private const val SMALLEST = 8.0
  private const val LARGEST = 13.0

  /** Metres between two places, at least: one to a neighbourhood. */
  private const val LEAST_APART = 190.0

  private const val CLEAR_OF_MARKET = 90.0

  /** Metres between the paving and a house wall. */
  private const val CLEAR_OF_HOUSES = 1.5

  private const val SIZE_SALT = 0x91L
}
