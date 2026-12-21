package net.bestia.bus.contract

import kotlin.math.abs
import kotlin.math.hypot

/**
 * Drops the points of an outline that lie closer than [tolerance] metres to the line their neighbours draw
 * (Ramer–Douglas–Peucker), so a province border far out on the map is a few dozen points, not thousands.
 *
 * A line comes out the same whichever way it is walked, so two outlines that share a stretch between pinned
 * points still share it after simplification.
 */
internal object PolygonSimplifier {

  /** The simplified ring, and where its [pinned] points ended up in it. */
  data class Result(val points: List<MapPoint>, val pinned: List<Int>)

  fun simplify(points: List<MapPoint>, pinned: List<Int>, tolerance: Double): Result {
    if (points.size <= MIN_POINTS) {
      return Result(points, pinned)
    }

    // A closed ring with no pin has no natural ends; the farthest point from the first splits it into two lines.
    val stops = pinned.distinct().sorted().ifEmpty { listOf(0, points.indices.maxBy { distance(points[0], points[it]) }).distinct() }
    val ring = ArrayList<MapPoint>()
    val ringPinned = ArrayList<Int>()
    for ((i, from) in stops.withIndex()) {
      val to = if (i + 1 < stops.size) stops[i + 1] else stops[0] + points.size
      val line = (from..to).map { points[it % points.size] }
      if (from in pinned) ringPinned.add(ring.size)
      ring.addAll(simplifyLine(line, tolerance).dropLast(1))
    }

    return if (ring.size >= MIN_POINTS) Result(ring, ringPinned) else Result(points, pinned)
  }

  private fun simplifyLine(line: List<MapPoint>, tolerance: Double): List<MapPoint> {
    if (line.size < 3) {
      return line
    }

    // Measured against the ends in one fixed order, so the walk the other way gets the same bits and the same split.
    val (a, b) = if (ORDER.compare(line.first(), line.last()) <= 0) line.first() to line.last() else line.last() to line.first()
    var farthest = 0
    var farthestDistance = -1.0
    for (i in 1 until line.size - 1) {
      val d = distanceToLine(line[i], a, b)
      if (d > farthestDistance || (d == farthestDistance && ORDER.compare(line[i], line[farthest]) < 0)) {
        farthest = i
        farthestDistance = d
      }
    }

    if (farthestDistance <= tolerance) {
      return listOf(line.first(), line.last())
    }

    val left = simplifyLine(line.subList(0, farthest + 1), tolerance)
    val right = simplifyLine(line.subList(farthest, line.size), tolerance)
    return left + right.drop(1)
  }

  private fun distanceToLine(point: MapPoint, start: MapPoint, end: MapPoint): Double {
    val length = distance(start, end)
    if (length == 0.0) {
      return distance(point, start)
    }

    val cross = (end.east - start.east) * (start.north - point.north) - (start.east - point.east) * (end.north - start.north)
    return abs(cross) / length
  }

  private fun distance(a: MapPoint, b: MapPoint): Double {
    return hypot(a.east - b.east, a.north - b.north)
  }

  private val ORDER = compareBy<MapPoint>({ it.east }, { it.north })

  private const val MIN_POINTS = 3
}
