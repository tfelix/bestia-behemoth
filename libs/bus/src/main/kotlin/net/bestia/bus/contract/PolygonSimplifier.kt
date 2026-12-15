package net.bestia.bus.contract

import kotlin.math.abs
import kotlin.math.hypot

/**
 * Drops the points of an outline that lie closer than [tolerance] metres to the line their neighbours draw
 * (Ramer–Douglas–Peucker), so a province border far out on the map is a few dozen points, not thousands.
 */
internal object PolygonSimplifier {

  fun simplify(points: List<MapPoint>, tolerance: Double): List<MapPoint> {
    if (points.size <= MIN_POINTS) {
      return points
    }

    // A closed ring has no natural ends; the farthest point from the first splits it into two open lines.
    val far = points.indices.maxBy { distance(points[0], points[it]) }
    val first = simplifyLine(points.subList(0, far + 1), tolerance)
    val second = simplifyLine(points.subList(far, points.size) + points[0], tolerance)
    val ring = first + second.drop(1).dropLast(1)

    return if (ring.size >= MIN_POINTS) ring else points
  }

  private fun simplifyLine(line: List<MapPoint>, tolerance: Double): List<MapPoint> {
    if (line.size < 3) {
      return line
    }

    val start = line.first()
    val end = line.last()
    var farthest = 0
    var farthestDistance = 0.0
    for (i in 1 until line.size - 1) {
      val d = distanceToLine(line[i], start, end)
      if (d > farthestDistance) {
        farthest = i
        farthestDistance = d
      }
    }

    if (farthestDistance <= tolerance) {
      return listOf(start, end)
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

  private const val MIN_POINTS = 3
}
