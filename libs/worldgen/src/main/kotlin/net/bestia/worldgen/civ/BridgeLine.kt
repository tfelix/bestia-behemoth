package net.bestia.worldgen.civ

import net.bestia.worldgen.vector.Vec2d
import kotlin.math.abs

/**
 * How a bridge lies, and how a way runs onto it.
 *
 * A bridge is built of the parts a player builds one from, and those sit on the block grid. So a deck runs
 * along a grid axis, never askew, and the way that meets it at any other bearing bends into it first.
 */
internal object BridgeLine {

  /** The grid axis most square to a river flowing along [downstream], pointing the way [heading] does. */
  fun across(downstream: Vec2d, heading: Vec2d): Vec2d {
    val axis = if (abs(downstream.x) < abs(downstream.y)) Vec2d(1.0, 0.0) else Vec2d(0.0, 1.0)
    return if ((axis dot heading) < 0.0) -axis else axis
  }

  /**
   * The way from [from] onto a deck that starts at [head] and runs along [bearing]: a curve that arrives
   * along the deck. It leaves [from] along [leaving] where the way already has a direction there.
   *
   * The points after [from], [head] the last of them.
   */
  fun approach(from: Vec2d, leaving: Vec2d?, head: Vec2d, bearing: Vec2d): List<Vec2d> {
    val reach = from.distanceTo(head) / 3.0
    val first = if (leaving == null) from else from + leaving * reach
    val second = head - bearing * reach

    return (1..APPROACH_PIECES).map { piece ->
      val t = piece.toDouble() / APPROACH_PIECES
      val u = 1.0 - t
      from * (u * u * u) + first * (3.0 * u * u * t) + second * (3.0 * u * t * t) + head * (t * t * t)
    }
  }

  private const val APPROACH_PIECES = 6
}
