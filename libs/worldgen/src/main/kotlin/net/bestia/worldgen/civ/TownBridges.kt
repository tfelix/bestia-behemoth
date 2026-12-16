package net.bestia.worldgen.civ

import net.bestia.worldgen.vector.Polyline
import net.bestia.worldgen.vector.Vec2d
import kotlin.math.abs

/**
 * Where a town bridges the river that runs through it.
 *
 * A road bridges where it happens to cross, which is once. A town on both banks needs more than that: its
 * people cross to the market and back every day, and a quarter three hundred metres from the only bridge is a
 * quarter nobody would have built.
 *
 * A bridge goes where a street already stands near the water on both banks, and no nearer the next crossing
 * than [SPACING]. It joins the two streets in a straight line, so it is found after the streets are laid.
 */
internal object TownBridges {

  /** One crossing: the street junction on each bank that it joins, and where it meets the water. */
  class Bridge(val from: Vec2d, val to: Vec2d, val crossing: Vec2d, val channelWidth: Double) {
    val bearing: Vec2d get() = (to - from).normalized()
  }

  fun of(
    graph: StreetGraph,
    frame: TownFrame,
    channels: List<Polyline>,
    channelWidthAt: (Vec2d) -> Double
  ): List<Bridge> {
    val out = ArrayList<Bridge>()
    val junctions = graph.nodes.indices.filter { graph.degreeOf(it) > 0 }.map { graph.nodes[it] }

    for (channel in channels) {
      // Where a road already crosses. Counted as crossings so no bridge is built beside the road's own.
      val crossed = ArrayList<Double>()
      val candidates = ArrayList<Candidate>()

      var s = 0.0
      while (s <= channel.length) {
        val at = channel.pointAt(s)
        if (frame.encloses(at)) {
          if (frame.roads.any { it.project(at).distance < ROAD_AT_HAND }) crossed.add(s)
          candidateAt(channel, s, junctions, channelWidthAt(at))?.let { candidates.add(it) }
        }
        s += STEP
      }

      // The shortest crossings first: they are the ones that would have been built first.
      for (candidate in candidates.sortedWith(compareBy({ it.cost }, { it.s }))) {
        if (crossed.any { abs(it - candidate.s) < SPACING }) continue
        crossed.add(candidate.s)
        out.add(candidate.bridge)
      }
    }

    return out
  }

  private class Candidate(val s: Double, val cost: Double, val bridge: Bridge)

  /** The bridge across [channel] at [s], if a street junction stands within reach on each bank. */
  private fun candidateAt(channel: Polyline, s: Double, junctions: List<Vec2d>, width: Double): Candidate? {
    val at = channel.pointAt(s)
    val downstream = channel.tangentAt(s)
    val across = downstream.perpendicular()

    val left = bridgehead(at, downstream, across, width, junctions) ?: return null
    val right = bridgehead(at, downstream, -across, width, junctions) ?: return null

    val crossing = (0..CROSSING_SAMPLES)
      .map { left.lerp(right, it.toDouble() / CROSSING_SAMPLES) }
      .minBy { channel.project(it).distance }
    return Candidate(s, left.distanceTo(right), Bridge(left, right, crossing, width))
  }

  /** The nearest junction on the bank [towards], near enough abreast that the bridge crosses square. */
  private fun bridgehead(at: Vec2d, downstream: Vec2d, towards: Vec2d, width: Double, junctions: List<Vec2d>): Vec2d? {
    return junctions
      .filter { junction ->
        val offset = junction - at
        (offset dot towards) > width * 0.5 && abs(offset dot downstream) < ABREAST && offset.length < REACH
      }
      .minByOrNull { it.distanceSquaredTo(at) }
  }

  /** Metres of river between two crossings, at least. A block or so: no walk to a bridge is longer than this. */
  private const val SPACING = 140.0

  /** How far from the water a street may stand and still be joined to a bridge. Metres. */
  private const val REACH = 90.0

  /** How far up or down the river from the crossing a bridgehead may stand. Past it the bridge runs askew. */
  private const val ABREAST = 28.0

  /** Metres from a road within which the river is taken to be crossed by that road. */
  private const val ROAD_AT_HAND = 25.0

  private const val STEP = 12.0

  private const val CROSSING_SAMPLES = 32
}
