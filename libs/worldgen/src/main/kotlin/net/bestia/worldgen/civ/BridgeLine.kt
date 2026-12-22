package net.bestia.worldgen.civ

import net.bestia.worldgen.vector.Vec2d
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * How a bridge lies, and how a way runs onto it.
 *
 * A bridge is built of the parts a player builds one from, and those sit on the block grid. So a deck runs
 * along a grid axis, never askew, and the way that meets it at any other bearing bends into it first.
 */
internal object BridgeLine {

  /** The grid axis most square to a river flowing along [downstream], pointing to the bank [heading] crosses to. */
  fun across(downstream: Vec2d, heading: Vec2d): Vec2d {
    val axis = if (abs(downstream.x) < abs(downstream.y)) EAST else NORTH
    return toBankOf(axis, downstream, heading)
  }

  /**
   * [across] for a road that already has a line of its own.
   *
   * Either axis crosses a river that runs near the diagonal, and only one of them runs the road's way: a deck along
   * the other would lie across its own road. [diagonal] is how near is near: the smaller share of the river's
   * direction over the larger, zero along an axis and one on the diagonal.
   */
  fun acrossFor(downstream: Vec2d, heading: Vec2d, diagonal: Double): Vec2d {
    val east = abs(downstream.x)
    val north = abs(downstream.y)
    if (min(east, north) < diagonal * max(east, north)) return across(downstream, heading)

    return listOf(EAST, NORTH).map { toBankOf(it, downstream, heading) }.maxBy { it dot heading }
  }

  /**
   * [axis] or its opposite, whichever crosses the river to the same bank as [heading]. Not whichever is nearer to
   * [heading]: beside a road that crosses at a flat angle that one may lead back to the bank the road comes from.
   */
  private fun toBankOf(axis: Vec2d, downstream: Vec2d, heading: Vec2d): Vec2d {
    val left = downstream.perpendicular()
    return if ((axis dot left) * (heading dot left) < 0.0) -axis else axis
  }

  private val EAST = Vec2d(1.0, 0.0)
  private val NORTH = Vec2d(0.0, 1.0)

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
