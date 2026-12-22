package net.bestia.zone.wanderer

import kotlin.math.hypot
import kotlin.math.roundToLong

/** A way on the map in voxels, without heights: whoever stands on it asks the ground. */
class WanderRoute(val points: List<Point>) {

  data class Point(val x: Long, val y: Long) {

    fun distanceTo(other: Point): Double {
      return hypot((other.x - x).toDouble(), (other.y - y).toDouble())
    }
  }

  init {
    require(points.isNotEmpty()) { "A route needs a point to stand on" }
  }

  /** Tiles from the start to each point. */
  private val reached: DoubleArray = DoubleArray(points.size).also { sums ->
    for (i in 1..points.lastIndex) sums[i] = sums[i - 1] + points[i - 1].distanceTo(points[i])
  }

  val length: Double
    get() {
      return reached.last()
    }

  /** Where one stands after [tiles], held to the two ends. */
  fun at(tiles: Double): Point {
    if (tiles <= 0.0) return points.first()
    if (tiles >= length) return points.last()

    val found = reached.binarySearch(tiles)
    val next = if (found >= 0) found else -found - 1
    val from = points[next - 1]
    val to = points[next]
    val share = (tiles - reached[next - 1]) / (reached[next] - reached[next - 1])

    return Point(from.x + ((to.x - from.x) * share).roundToLong(), from.y + ((to.y - from.y) * share).roundToLong())
  }

  fun encode(): String {
    return points.joinToString(";") { "${it.x},${it.y}" }
  }

  companion object {
    fun decode(text: String): WanderRoute {
      return WanderRoute(text.split(';').map { point ->
        val (x, y) = point.split(',')
        Point(x.toLong(), y.toLong())
      })
    }
  }
}
