package net.bestia.zone.cartography.render

import net.bestia.worldgen.civ.RoadClass
import net.bestia.worldgen.render.Viewport
import net.bestia.worldgen.vector.FeatureKind
import net.bestia.worldgen.vector.PolylineFeature
import net.bestia.worldgen.vector.Profiles
import net.bestia.worldgen.vector.VectorFeature
import java.awt.geom.Line2D
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min

/**
 * The country's roads on a town plan: to scale, and handed over to the town's streets without a step.
 *
 * The atlas inks a road a pixel wide, which at a metre to the pixel is a hairline beside a street ten metres
 * across. Drawn to scale the road is a band, and a band has an end. A road becomes the high street where it
 * enters a town, so it is drawn up to where a street lies on it and no further, and over the last stretch it
 * narrows to that street's width. The reader sees one way that changes surface, not two that meet.
 */
internal object PlanRoads {

  /** A short length of road at one width. Drawn round-capped, so a run of them is one band. */
  class Piece(val line: Line2D.Double, val pixels: Float, val roadClass: RoadClass)

  fun pieces(view: Viewport, features: List<VectorFeature>): List<Piece> {
    val streets = features
      .filterIsInstance<PolylineFeature>()
      // A track between fields is a street with a road class. A road passes it by, it does not end at it.
      .filter { it.kind == FeatureKind.STREET && RoadClass.of(it) == null }
      .flatMap { street -> street.centerline.points.zipWithNext { a, b -> Lying(a.x, a.y, b.x, b.y, halfWidthOf(street)) } }

    val reach = TAPER + STEP
    val bounds = view.bounds.expanded(view.metresPerPixel * MARGIN_PIXELS + reach)

    // Heaviest first, and of two alike the one with the lower id: that is the road a town lays its street on
    // where two share a corridor, so it is the one that keeps the ground and the other gives way beside it.
    val roads = features
      .filterIsInstance<PolylineFeature>()
      .filter { it.kind == FeatureKind.ROAD }
      .sortedWith(compareByDescending<PolylineFeature> { RoadClass.of(it)?.ordinal ?: -1 }.thenBy { it.id.value })

    val drawn = ArrayList<Lying>()
    val perRoad = ArrayList<List<Piece>>()
    for (road in roads) {
      val roadClass = RoadClass.of(road) ?: RoadClass.TRAIL
      val runs = runsInView(road, bounds.minX, bounds.minY, bounds.maxX, bounds.maxY)
      perRoad.add(runs.flatMap { run -> piecesOf(view, run, roadClass, streets, drawn) })
      for (run in runs) {
        run.zipWithNext { a, b -> drawn.add(Lying(a[0], a[1], b[0], b[1], roadClass.halfWidth)) }
      }
    }

    // Lightest first on the paper, so a heavier road crossing a lighter one is drawn over it.
    return perRoad.reversed().flatten()
  }

  /** A street segment and half its width, in metres. */
  private class Lying(val ax: Double, val ay: Double, val bx: Double, val by: Double, val half: Double) {

    /** Metres from the segment to a point beside it. Endless for a point past either end: that is not beside. */
    fun distanceBeside(x: Double, y: Double): Double {
      val dx = bx - ax
      val dy = by - ay
      val length = hypot(dx, dy)
      if (length == 0.0) return hypot(x - ax, y - ay)

      val along = ((x - ax) * dx + (y - ay) * dy) / length
      if (along < -PAST_END || along > length + PAST_END) return Double.MAX_VALUE
      return abs((x - ax) * dy - (y - ay) * dx) / length
    }
  }

  /** The road in even steps, as the stretches of it that pass through the view. */
  private fun runsInView(road: PolylineFeature, minX: Double, minY: Double, maxX: Double, maxY: Double): List<List<DoubleArray>> {
    val runs = ArrayList<List<DoubleArray>>()
    var run = ArrayList<DoubleArray>()
    val points = road.centerline.points

    for (i in 0 until points.size - 1) {
      val a = points[i]
      val b = points[i + 1]
      val outside = max(a.x, b.x) < minX || min(a.x, b.x) > maxX || max(a.y, b.y) < minY || min(a.y, b.y) > maxY
      if (outside) {
        if (run.size > 1) runs.add(run)
        run = ArrayList()
        continue
      }

      val steps = max(1, ceil(hypot(b.x - a.x, b.y - a.y) / STEP).toInt())
      if (run.isEmpty()) run.add(doubleArrayOf(a.x, a.y))
      for (step in 1..steps) {
        val t = step.toDouble() / steps
        run.add(doubleArrayOf(a.x + (b.x - a.x) * t, a.y + (b.y - a.y) * t))
      }
    }
    if (run.size > 1) runs.add(run)

    return runs
  }

  private fun piecesOf(
    view: Viewport,
    run: List<DoubleArray>,
    roadClass: RoadClass,
    streets: List<Lying>,
    /** Roads already on the paper. One of them close beside this one is the same way, drawn once. */
    drawn: List<Lying>
  ): List<Piece> {
    // Half the width of the street lying on the road at each step, or null in open country.
    val street = arrayOfNulls<Double>(run.size)
    for ((i, point) in run.withIndex()) {
      street[i] = streets.filter { it.distanceBeside(point[0], point[1]) < ON_STREET }.maxOfOrNull { it.half }
    }
    dropShortStretches(street)

    // Metres to the nearest step a street lies on, and that street's half width: one pass each way.
    val toStreet = DoubleArray(run.size) { Double.MAX_VALUE }
    val streetHalf = DoubleArray(run.size) { roadClass.halfWidth }
    for (order in listOf(run.indices, run.indices.reversed())) {
      var metres = Double.MAX_VALUE
      var half = roadClass.halfWidth
      for (i in order) {
        val here = street[i]
        if (here != null) {
          metres = 0.0
          half = here
        } else if (metres != Double.MAX_VALUE) {
          metres += STEP
        }
        if (metres < toStreet[i]) {
          toStreet[i] = metres
          streetHalf[i] = half
        }
      }
    }

    val doubled = BooleanArray(run.size) { i -> drawn.any { it.distanceBeside(run[i][0], run[i][1]) < ON_STREET } }

    val out = ArrayList<Piece>()
    for (i in 0 until run.size - 1) {
      if (doubled[i] && doubled[i + 1]) continue
      // Under a street at both ends: the street is drawn here, not the road.
      if (street[i] != null && street[i + 1] != null) continue

      val open = (min(toStreet[i], toStreet[i + 1]) / TAPER).coerceIn(0.0, 1.0)
      val eased = open * open * (3.0 - 2.0 * open)
      val half = streetHalf[i] + (roadClass.halfWidth - streetHalf[i]) * eased
      val pixels = (half * 2.0 / view.metresPerPixel).coerceAtLeast(MIN_PIXELS).toFloat()
      val line = Line2D.Double(
        view.screenX(run[i][0]), view.screenY(run[i][1]),
        view.screenX(run[i + 1][0]), view.screenY(run[i + 1][1])
      )
      out.add(Piece(line, pixels, roadClass))
    }
    return out
  }

  /**
   * Forgets a street that lies on the road for a few steps only.
   *
   * That is a lane joining the road or a street crossing it, not the road turned high street, and the road
   * must not narrow for it.
   */
  private fun dropShortStretches(street: Array<Double?>) {
    var from = -1
    for (i in 0..street.size) {
      val lying = i < street.size && street[i] != null
      if (lying && from < 0) from = i
      if (!lying && from >= 0) {
        val touchesEnd = from == 0 || i == street.size
        if (!touchesEnd && (i - from) * STEP < SHORTEST_HIGH_STREET) {
          for (j in from until i) street[j] = null
        }
        from = -1
      }
    }
  }

  private fun halfWidthOf(street: PolylineFeature): Double {
    val channel = street.stations.channel(Profiles.CHANNEL_HALF_WIDTH)
    return if (channel < 0) 0.0 else street.stations.sample(channel, 0.5)
  }

  /** Metres between two points a road is measured at. */
  private const val STEP = 3.0

  /** Metres from a street within which the road is that street. Wide, because two roads often share a corridor
   * a few metres apart and the town lays its street on one of them only. */
  private const val ON_STREET = 12.0

  /** Metres over which a road narrows to the street it becomes. */
  private const val TAPER = 40.0

  /** Metres a street must lie on a road before the road gives way to it. */
  private const val SHORTEST_HIGH_STREET = 30.0

  /** Metres past a segment's end that still count as beside it, so a bend leaves no gap in what it covers. */
  private const val PAST_END = 2.0

  private const val MIN_PIXELS = 1.4
  private const val MARGIN_PIXELS = 24.0
}
