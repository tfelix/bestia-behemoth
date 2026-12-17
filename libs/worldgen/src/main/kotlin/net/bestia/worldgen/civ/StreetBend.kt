package net.bestia.worldgen.civ

import net.bestia.worldgen.vector.Vec2d
import kotlin.math.PI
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
  /** Where along the street it turns for its far junction, or null where it is one bow from end to end. */
  private val turnAt: Double?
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

  /** The street as a line from [from] to its other end. */
  fun line(from: Vec2d): List<Vec2d> {
    val forwards = from.distanceSquaredTo(start) < 1e-6
    val points = stops().map { u -> start + along * (u * length) + across * (height * shape(u)) }
    return if (forwards) points else points.reversed()
  }

  /** Where the line needs a point: evenly along a bow, and only in the turn of a street that is straight before it. */
  private fun stops(): List<Double> {
    val turn = turnAt ?: return (0..CURVE_PIECES).map { it.toDouble() / CURVE_PIECES }
    val straight = if (turn < 0.5) 1.0 - turn else turn
    val stops = listOf(0.0) + (0..CURVE_PIECES).map { straight + (1.0 - straight) * it / CURVE_PIECES }
    return if (turn < 0.5) stops.map { 1.0 - it }.reversed() else stops
  }

  private fun shape(u: Double): Double {
    val turn = turnAt ?: return sin(PI * u)
    return if (turn < 0.5) hook(1.0 - u, 1.0 - turn) else hook(u, turn)
  }

  private fun slope(u: Double): Double {
    val turn = turnAt ?: return PI * cos(PI * u)
    return if (turn < 0.5) -hookSlope(1.0 - u, 1.0 - turn) else hookSlope(u, turn)
  }

  /**
   * A straight run that aims a little beside the far junction, then one curve onto it past [turn].
   *
   * A long street is straight because it was laid out to somewhere, and bends only where it has to meet what
   * already stood there. The curve takes up the straight's slope where they meet, so there is no corner.
   */
  private fun hook(u: Double, turn: Double): Double {
    if (u <= turn) return u / turn
    val v = (u - turn) / (1.0 - turn)
    val rise = (1.0 - turn) / turn
    return 1.0 + rise * v - (1.0 + rise) * v * v
  }

  private fun hookSlope(u: Double, turn: Double): Double {
    if (u <= turn) return 1.0 / turn
    val v = (u - turn) / (1.0 - turn)
    val rise = (1.0 - turn) / turn
    return (rise - 2.0 * (1.0 + rise) * v) / (1.0 - turn)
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

      if (kind > 1.0 - STRAIGHT_SHARE) return null

      val bow = length * (LEAST_BOW + roll(key, BOW_SALT) * (MOST_BOW - LEAST_BOW))
      val turnAt = when {
        length < SHORTEST_HOOKED -> null
        roll(key, END_SALT) < 0.5 -> HOOK_TURN
        else -> 1.0 - HOOK_TURN
      }
      return StreetBend(start, along, length, across, min(bow, HIGHEST_BOW), turnAt)
    }

    /** Below this a street is too short to read as bent. Metres. */
    private const val SHORTEST_BENT = 36.0

    /** Share of streets left straight: a town where everything curves is as uniform as one where nothing does. */
    private const val STRAIGHT_SHARE = 0.5

    /** How far a curve bows off the line, as shares of its length, and the most in metres. */
    private const val LEAST_BOW = 0.04
    private const val MOST_BOW = 0.1
    private const val HIGHEST_BOW = 10.0

    /** From this length a street runs straight and turns at one end. A shorter one is all turn, so it bows. Metres. */
    private const val SHORTEST_HOOKED = 80.0

    /** Share of a hooked street that is straight before it turns. */
    private const val HOOK_TURN = 0.7

    private const val CURVE_PIECES = 6

    private const val KIND_SALT = 0x81L
    private const val SIDE_SALT = 0x82L
    private const val BOW_SALT = 0x83L
    private const val END_SALT = 0x84L
  }
}
