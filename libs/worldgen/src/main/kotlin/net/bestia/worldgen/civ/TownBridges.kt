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
 * than [SPACING]. Its deck lies along the grid, see [BridgeLine], and a street curves onto it from either
 * bank, so it is found after the streets are laid.
 */
internal object TownBridges {

  /**
   * One crossing: the street junction on each bank that it joins, and the deck between them.
   *
   * [bearing] points from [from] to [to] and [span] is the deck's length, [crossing] its middle.
   */
  class Bridge(val from: Vec2d, val to: Vec2d, val crossing: Vec2d, val bearing: Vec2d, val span: Double) {
    val headFrom: Vec2d get() = crossing - bearing * (span * 0.5)
    val headTo: Vec2d get() = crossing + bearing * (span * 0.5)

    /** The street over this bridge: onto the deck from one junction, across, and off it to the other. */
    fun street(rank: Int): List<StreetSegment> {
      val line = listOf(from) +
          BridgeLine.approach(from, null, headFrom, bearing) +
          BridgeLine.approach(to, null, headTo, -bearing).reversed() +
          to
      return line.zipWithNext { a, b -> StreetSegment(a, b, rank) }
    }
  }

  fun of(
    graph: StreetGraph,
    frame: TownFrame,
    channels: List<Polyline>,
    bank: Double,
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
          candidateAt(channel, s, junctions, channelWidthAt(at), bank)?.let { candidates.add(it) }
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

  /**
   * The bridge across [channel] at [s], if a street junction stands within reach on each bank.
   *
   * [bank] is how far from the water's edge a street stands, so how far past it the deck reaches.
   */
  private fun candidateAt(channel: Polyline, s: Double, junctions: List<Vec2d>, width: Double, bank: Double): Candidate? {
    val at = channel.pointAt(s)
    val downstream = channel.tangentAt(s)
    val bearing = BridgeLine.across(downstream, downstream.perpendicular())
    // A deck that is not square to the river is over water for longer than the river is wide.
    val span = width / abs(bearing dot downstream.perpendicular()) + bank * 2.0

    val from = bridgehead(at, -bearing, span, junctions) ?: return null
    val to = bridgehead(at, bearing, span, junctions) ?: return null

    return Candidate(s, from.distanceTo(to), Bridge(from, to, at, bearing, span))
  }

  /** The nearest junction on the bank [towards], behind the deck's end and near enough in line with it. */
  private fun bridgehead(at: Vec2d, towards: Vec2d, span: Double, junctions: List<Vec2d>): Vec2d? {
    return junctions
      .filter { junction ->
        val offset = junction - at
        (offset dot towards) > span * 0.5 + SHORTEST_APPROACH &&
            abs(offset cross towards) < ABREAST &&
            offset.length < REACH
      }
      .minByOrNull { it.distanceSquaredTo(at) }
  }

  /** Metres of river between two crossings, at least. A block or so: no walk to a bridge is longer than this. */
  private const val SPACING = 140.0

  /** How far from the water a street may stand and still be joined to a bridge. Metres. */
  private const val REACH = 90.0

  /** How far to the side of the deck's line a bridgehead may stand. Past it the street doubles back to it. */
  private const val ABREAST = 28.0

  /** Metres from a road within which the river is taken to be crossed by that road. */
  private const val ROAD_AT_HAND = 25.0

  /** Metres of street between a junction and the deck, at least: room to turn onto it. */
  private const val SHORTEST_APPROACH = 10.0

  private const val STEP = 12.0
}
