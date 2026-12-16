package net.bestia.worldgen.civ

import net.bestia.worldgen.vector.Polyline
import net.bestia.worldgen.vector.Vec2d
import kotlin.math.atan2

/**
 * The lanes that carry a town's streets on into the country.
 *
 * A street that reaches the edge of town and stops reads as a drawing that ran out of paper. Nobody built it to
 * end there: it went on to the fields, or round to the road. So every street that ends blind at the edge goes on
 * as a lane. It turns towards a road if one is near enough ahead, and joins it; otherwise it runs out among the
 * fields and stops, which is where a field lane does stop.
 */
internal object TownLanes {

  fun of(
    graph: StreetGraph,
    frame: TownFrame,
    dry: (Vec2d) -> Boolean,
    roll: (Long, Long) -> Double
  ): List<Polyline> {
    val out = ArrayList<Polyline>()

    for (node in graph.nodes.indices) {
      if (graph.degreeOf(node) != 1) continue

      val end = graph.nodes[node]
      val before = graph.nodes[graph.across(graph.edgesAt(node).single(), node)]
      val heading = (end - before).normalized()

      // A street that ends inside the town ends at something - water, a slope - and has nowhere to go on to.
      if (frame.encloses(end + heading * EDGE_AHEAD)) continue
      // A road's own end already is the way out.
      if (frame.roads.any { it.project(end).distance < ON_ROAD }) continue

      // Two lanes side by side serve the same fields. The first found stays, which is stable: nodes have an order.
      if (out.any { it.points.first().distanceTo(end) < LEAST_APART }) continue

      laneFrom(end, heading, frame, dry, roll)?.let { out.add(it) }
    }

    return out
  }

  private fun laneFrom(
    start: Vec2d,
    startHeading: Vec2d,
    frame: TownFrame,
    dry: (Vec2d) -> Boolean,
    roll: (Long, Long) -> Double
  ): Polyline? {
    val key = Math.round(start.x * 10.0) * 73_856_093L xor Math.round(start.y * 10.0) * 19_349_663L
    val length = SHORTEST + roll(key, LENGTH_SALT) * (LONGEST - SHORTEST)
    // Half run straight: a lane bends for a reason, and most have none.
    val drift = if (roll(key, STRAIGHT_SALT) < 0.5) 0.0 else (roll(key, DRIFT_SALT) - 0.5) * 2.0 * MOST_DRIFT

    val points = arrayListOf(start)
    var at = start
    var heading = startHeading
    var walked = 0.0
    var outOfTown = false

    while (true) {
      val road = roadAhead(at, heading, frame)
      // A lane making for a road is not cut short of it.
      if (walked >= (if (road != null) ROAD_REACH * 1.5 else length)) break
      if (road != null && road.distanceTo(at) < STEP * 1.5) {
        points.add(road)
        break
      }

      heading = if (road != null) turned(heading, (road - at).normalized(), MOST_TURN) else heading.rotated(drift)
      val next = at + heading * STEP
      if (!dry(next)) break

      // The town's edge is ragged, so the first steps may still be inside it. Once out, the lane stays out.
      val inTown = frame.encloses(next)
      if (inTown && (outOfTown || walked >= EDGE_AHEAD)) break
      outOfTown = outOfTown || !inTown

      points.add(next)
      at = next
      walked += STEP
    }

    return if (outOfTown && points.size >= 3) Polyline(points) else null
  }

  /** The nearest point of a road in front of [at], if one is near enough to make for. */
  private fun roadAhead(at: Vec2d, heading: Vec2d, frame: TownFrame): Vec2d? {
    return frame.roads
      .map { it.project(at).point }
      .filter { it.distanceTo(at) < ROAD_REACH && ((it - at).normalized() dot heading) > AHEAD_COS }
      .minByOrNull { it.distanceSquaredTo(at) }
  }

  /** [heading] turned towards [wanted], by no more than [most] radians. */
  private fun turned(heading: Vec2d, wanted: Vec2d, most: Double): Vec2d {
    val turn = atan2(heading.x * wanted.y - heading.y * wanted.x, heading dot wanted)
    return heading.rotated(turn.coerceIn(-most, most))
  }

  /** Metres past its end a street must leave the town within, to count as ending at the edge. */
  private const val EDGE_AHEAD = 45.0

  private const val ON_ROAD = 1.5

  /** How long a lane runs when it reaches no road. Metres. */
  private const val SHORTEST = 60.0
  private const val LONGEST = 220.0

  /** How far off a road may be and still draw a lane to it. Metres. */
  private const val ROAD_REACH = 400.0

  /** Cosine of the widest angle off its heading a lane looks for a road: 70 degrees. It never doubles back. */
  private const val AHEAD_COS = 0.34

  /** Radians a lane turns per step towards a road: 14 degrees, a bend a cart takes without slowing. */
  private const val MOST_TURN = 0.24

  /** Radians per step a lane with no road to make for may wander. One side throughout, so it bows, not wiggles. */
  private const val MOST_DRIFT = 0.04

  /** Metres between the starts of two lanes, at least. */
  private const val LEAST_APART = 150.0

  private const val STEP = 18.0

  private const val LENGTH_SALT = 0x4C41_4E45L
  private const val DRIFT_SALT = 0x4C41_4E46L
  private const val STRAIGHT_SALT = 0x4C41_4E47L
}
