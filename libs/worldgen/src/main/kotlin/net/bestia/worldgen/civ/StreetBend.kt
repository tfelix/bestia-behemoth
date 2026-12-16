package net.bestia.worldgen.civ

import net.bestia.worldgen.vector.Vec2d
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

/**
 * How one street leaves the straight line between its two junctions.
 *
 * A patch edge is straight because a patch is a convex polygon, and everything that cuts and insets patches
 * needs it to stay one. So the patch keeps its straight edge and the *street* bends: the line that is drawn, and
 * the row of plots on each side of it, follow this instead.
 *
 * It belongs to the edge and not to either patch, so it is made from the edge's two ends in a fixed order. Both
 * patches then ask the same bend and their rows face each other across one street.
 */
internal class StreetBend private constructor(
  private val start: Vec2d,
  private val along: Vec2d,
  private val length: Double,
  private val across: Vec2d,
  private val height: Double,
  private val elbow: Boolean
) {

  /** A point on the street and the way the street runs there, for a walker who set out from [from]. */
  class Station(val point: Vec2d, val heading: Vec2d)

  /** The street [metres] along from the end [from], which must be one of its two ends. */
  fun at(from: Vec2d, metres: Double): Station {
    val forwards = from.distanceSquaredTo(start) < 1e-6
    val u = (if (forwards) metres / length else 1.0 - metres / length).coerceIn(0.0, 1.0)

    val point = start + along * (u * length) + across * (height * shape(u))
    val heading = (along + across * (height * slope(u) / length)).normalized()
    return Station(point, if (forwards) heading else -heading)
  }

  /** How far the street stands off the straight line at [metres] from [from], as a vector. */
  fun offsetAt(from: Vec2d, metres: Double): Vec2d {
    val forwards = from.distanceSquaredTo(start) < 1e-6
    val u = (if (forwards) metres / length else 1.0 - metres / length).coerceIn(0.0, 1.0)
    return across * (height * shape(u))
  }

  /** The street as a line from [from] to its other end, in as many pieces as its shape needs. */
  fun line(from: Vec2d): List<Vec2d> {
    val pieces = if (elbow) 2 else CURVE_PIECES
    return (0..pieces).map { at(from, length * it / pieces).point }
  }

  private fun shape(u: Double): Double {
    return if (elbow) 1.0 - abs(2.0 * u - 1.0) else sin(PI * u)
  }

  private fun slope(u: Double): Double {
    return when {
      !elbow -> PI * cos(PI * u)
      u < 0.5 -> 2.0
      else -> -2.0
    }
  }

  companion object {

    /**
     * The bend of the street between [a] and [b], or null where it runs straight.
     *
     * @param roll keyed roll of the town. The key is the edge's own position, so it does not matter which patch
     *   asks or which way round it names the ends.
     */
    fun of(a: Vec2d, b: Vec2d, roll: (Long, Long) -> Double): StreetBend? {
      val ordered = if (a.x < b.x || (a.x == b.x && a.y <= b.y)) a to b else b to a
      val start = ordered.first
      val span = ordered.second - start
      val length = span.length
      if (length < SHORTEST_BENT) return null

      val key = Math.round(start.x * 10.0) * 73_856_093L xor Math.round(start.y * 10.0) * 19_349_663L xor
        Math.round(ordered.second.x * 10.0) * 83_492_791L xor Math.round(ordered.second.y * 10.0) * 2_654_435_761L
      val kind = roll(key, KIND_SALT)
      val side = if (roll(key, SIDE_SALT) < 0.5) -1.0 else 1.0
      val along = span * (1.0 / length)
      val across = along.perpendicular() * side

      // An elbow is a right angle only at half the street's length off the line, so it fits a short street and
      // would swallow the blocks either side of a long one.
      if (length <= LONGEST_ELBOW && kind < ELBOW_SHARE) {
        return StreetBend(start, along, length, across, length * 0.5, elbow = true)
      }
      if (kind > 1.0 - STRAIGHT_SHARE) return null

      val bow = length * (LEAST_BOW + roll(key, BOW_SALT) * (MOST_BOW - LEAST_BOW))
      return StreetBend(start, along, length, across, min(bow, HIGHEST_BOW), elbow = false)
    }

    /** Below this a street is too short to read as bent. Metres. */
    private const val SHORTEST_BENT = 36.0

    /** The longest street that may turn a right angle, and the share of those that do. */
    private const val LONGEST_ELBOW = 52.0
    private const val ELBOW_SHARE = 0.3

    /** Share of streets left straight: a town where everything curves is as uniform as one where nothing does. */
    private const val STRAIGHT_SHARE = 0.3

    /** How far a curve bows off the line, as shares of its length, and the most in metres. */
    private const val LEAST_BOW = 0.04
    private const val MOST_BOW = 0.13
    private const val HIGHEST_BOW = 14.0

    private const val CURVE_PIECES = 6

    private const val KIND_SALT = 0x81L
    private const val SIDE_SALT = 0x82L
    private const val BOW_SALT = 0x83L
  }
}
