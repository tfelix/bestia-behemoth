package net.bestia.zone.navigation.route

import kotlin.math.hypot
import kotlin.math.roundToLong

/** A way on the map in voxels. Whoever stands on a point without a height asks the ground. */
class GroundRoute(val points: List<Point>) {

  /** @property z set only where the way does not lie on the surface, as in a cave */
  data class Point(val x: Long, val y: Long, val z: Long? = null) {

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

    return Point(between(from.x, to.x, share), between(from.y, to.y, share), heightBetween(from, to, share))
  }

  fun encode(): String {
    return points.joinToString(";") { listOfNotNull(it.x, it.y, it.z).joinToString(",") }
  }

  private fun heightBetween(from: Point, to: Point, share: Double): Long? {
    if (from.z == null || to.z == null) return null

    return between(from.z, to.z, share)
  }

  private fun between(from: Long, to: Long, share: Double): Long {
    return from + ((to - from) * share).roundToLong()
  }

  companion object {
    fun decode(text: String): GroundRoute {
      return GroundRoute(text.split(';').map { point ->
        val numbers = point.split(',').map { it.toLong() }
        Point(numbers[0], numbers[1], numbers.getOrNull(2))
      })
    }
  }
}
