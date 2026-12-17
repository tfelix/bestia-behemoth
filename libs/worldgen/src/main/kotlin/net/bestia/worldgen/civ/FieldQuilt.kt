package net.bestia.worldgen.civ

import net.bestia.worldgen.vector.Polyline
import net.bestia.worldgen.vector.Vec2d
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * The ground round a settlement, cut into plots a field can be sown on.
 *
 * Cut by halving, again and again, each time somewhere off the middle. Every cut runs along the world's grid,
 * so a plot is a rectangle a player's own plot lines up with. But no two cuts fall the same distance apart, so
 * no two plots are the same size. Equal squares, which this used to be, read as a chessboard.
 *
 * The first cuts are the tracks: they divide ground big enough that somebody has to get into the middle of it.
 * The later ones are hedges between neighbours.
 */
internal class FieldQuilt private constructor(val plots: List<Plot>, private val tracks: List<Cut>) {

  /** One rectangle of ground, and which of its sides a track runs along. */
  class Plot(
    val key: Long,
    private val minX: Double,
    private val minY: Double,
    private val maxX: Double,
    private val maxY: Double,
    private val trackSides: Int
  ) {

    val centre: Vec2d = Vec2d((minX + maxX) * 0.5, (minY + maxY) * 0.5)

    /** What may be sown, counter-clockwise: the plot less half a track or half a hedge on each side. */
    fun outline(): List<Vec2d> {
      val west = minX + marginOn(WEST)
      val east = maxX - marginOn(EAST)
      val south = minY + marginOn(SOUTH)
      val north = maxY - marginOn(NORTH)
      return listOf(Vec2d(west, south), Vec2d(east, south), Vec2d(east, north), Vec2d(west, north))
    }

    /** The stretch of the line [cut] this plot lies along, on the low or the high side of it. Null for neither. */
    fun along(cut: Cut, lowSide: Boolean): ClosedFloatingPointRange<Double>? {
      val edge = when {
        cut.northSouth && lowSide -> maxX
        cut.northSouth -> minX
        lowSide -> maxY
        else -> minY
      }
      if (abs(edge - cut.at) > ON_LINE) return null
      return if (cut.northSouth) minY..maxY else minX..maxX
    }

    /** Whether [other] lies against this plot: the two share a stretch of side, not only a corner. */
    fun adjoins(other: Plot): Boolean {
      val alongX = minOf(maxX, other.maxX) - maxOf(minX, other.minX)
      val alongY = minOf(maxY, other.maxY) - maxOf(minY, other.minY)
      return (abs(alongX) < ON_LINE && alongY > ON_LINE) || (abs(alongY) < ON_LINE && alongX > ON_LINE)
    }

    private fun marginOn(side: Int): Double {
      return if (trackSides and side != 0) TRACK * 0.5 else HEDGE * 0.5
    }
  }

  /** One cut wide enough for a track: a grid line, and the stretch of it that was cut. */
  class Cut(val northSouth: Boolean, val at: Double, val from: Double, val to: Double)

  /**
   * The tracks among [worked]: each stretch of a track cut that has a sown plot on both sides.
   *
   * Not along the outside too. A track is worn by those who work the ground either side of it, and one that
   * frames the last field leads nowhere. But a track does run on past one field's side where that brings it
   * to another track: nobody stops a cart short of the way it was making for.
   */
  fun tracksAmong(worked: List<Plot>): List<Polyline> {
    val runs = ArrayList<Run>()
    for (cut in tracks) {
      val low = worked.mapNotNull { it.along(cut, lowSide = true) }
      val high = worked.mapNotNull { it.along(cut, lowSide = false) }
      if (low.isEmpty() || high.isEmpty()) continue

      val sides = { at: Double -> (if (low.any { at in it }) 1 else 0) + (if (high.any { at in it }) 1 else 0) }
      var start = Double.NaN
      var at = cut.from
      while (at <= cut.to + GRID) {
        val between = at <= cut.to && sides(at) == 2
        if (between && start.isNaN()) start = at
        if (!between && !start.isNaN()) {
          if (at - GRID - start >= SHORTEST_TRACK) runs.add(Run(cut, start, at - GRID, sides))
          start = Double.NaN
        }
        at += GRID
      }
    }

    for (run in runs) {
      run.extendTo(runs)
    }
    return runs.map { it.line() }
  }

  /** One stretch of track along [cut]. [sides] says how many sides of the cut are sown at a place along it. */
  private class Run(val cut: Cut, var start: Double, var end: Double, private val sides: (Double) -> Int) {

    /** Runs each end on, past ground sown on one side only, to the nearest of [others] within [LONGEST_GAP]. */
    fun extendTo(others: List<Run>) {
      start = met(start, -GRID, others) ?: start
      end = met(end, GRID, others) ?: end
    }

    fun line(): Polyline {
      return if (cut.northSouth) Polyline(listOf(Vec2d(cut.at, start), Vec2d(cut.at, end))) else Polyline(listOf(Vec2d(start, cut.at), Vec2d(end, cut.at)))
    }

    private fun met(from: Double, step: Double, others: List<Run>): Double? {
      var at = from + step
      while (abs(at - from) <= LONGEST_GAP && at in cut.from..cut.to && sides(at) >= 1) {
        if (others.any { it !== this && it.passes(cut, at) }) return at
        at += step
      }
      return null
    }

    /** Whether this run lies at the place [along] on [other]: crossing it, or carrying on along the same line. */
    private fun passes(other: Cut, along: Double): Boolean {
      if (cut.northSouth == other.northSouth) {
        return abs(cut.at - other.at) < ON_LINE && along in start - MEETS..end + MEETS
      }
      return abs(cut.at - along) <= GRID * 0.5 && other.at in start - MEETS..end + MEETS
    }
  }

  private class Cutter(private val roll: (Long, Long) -> Double) {

    val plots = ArrayList<Plot>()
    val tracks = ArrayList<Cut>()

    fun cut(key: Long, minX: Double, minY: Double, maxX: Double, maxY: Double, trackSides: Int) {
      val width = maxX - minX
      val height = maxY - minY
      val area = width * height

      // Each piece decides for itself when it is small enough, which is what makes a big field lie beside a
      // bundle of small ones.
      val holding = SMALLEST_HOLDING + roll(key, HOLDING_SALT) * (LARGEST_HOLDING - SMALLEST_HOLDING)
      // Nor is it cut where the smaller half could come out too small to be worth a hedge.
      if (area <= holding || area * CUT_FROM < SMALLEST_FIELD || max(width, height) < SHORTEST_SIDE * 2.0) {
        share(key, minX, minY, maxX, maxY, trackSides)
        return
      }

      // Across the long way, so pieces stay near square until they are shared out in strips.
      val northSouth = when {
        width > height * NEAR_SQUARE -> true
        height > width * NEAR_SQUARE -> false
        else -> roll(key, WAY_SALT) < 0.5
      }
      val low = if (northSouth) minX else minY
      val high = if (northSouth) maxX else maxY
      val at = onGrid(low + (high - low) * (CUT_FROM + roll(key, CUT_SALT) * (CUT_TO - CUT_FROM)))

      val track = area >= TRACK_AREA
      if (track) tracks.add(if (northSouth) Cut(true, at, minY, maxY) else Cut(false, at, minX, maxX))

      if (northSouth) {
        cut(childKey(key, 1), minX, minY, at, maxY, trackSides.with(EAST, track))
        cut(childKey(key, 2), at, minY, maxX, maxY, trackSides.with(WEST, track))
      } else {
        cut(childKey(key, 1), minX, minY, maxX, at, trackSides.with(NORTH, track))
        cut(childKey(key, 2), minX, at, maxX, maxY, trackSides.with(SOUTH, track))
      }
    }

    /**
     * One holding as its fields: left whole, or shared out in strips side by side along its length.
     *
     * A strip is what one team ploughs: long and narrow, because a plough turns badly. The strips of a holding
     * are not equally wide, because the shares never were.
     */
    private fun share(key: Long, minX: Double, minY: Double, maxX: Double, maxY: Double, trackSides: Int) {
      val northSouth = maxY - minY >= maxX - minX
      val low = if (northSouth) minX else minY
      val across = if (northSouth) maxX - minX else maxY - minY

      val stripWidth = NARROWEST_STRIP + roll(key, STRIP_SALT) * (WIDEST_STRIP - NARROWEST_STRIP)
      val most = ((maxX - minX) * (maxY - minY) / SMALLEST_FIELD).toInt()
      val count = if (roll(key, WHOLE_SALT) < WHOLE_SHARE) 1 else min((across / stripWidth).roundToInt(), most)
      if (count < 2) {
        plots.add(Plot(key, minX, minY, maxX, maxY, trackSides))
        return
      }

      val shares = (0 until count).map { 1.0 + roll(childKey(key, it + 3), SHARE_SALT) * UNEVEN }
      val total = shares.sum()
      var from = low
      var given = 0.0
      for (strip in 0 until count) {
        given += shares[strip]
        val to = if (strip == count - 1) low + across else onGrid(low + across * given / total)
        if (to - from < GRID) continue

        // Only the two outer strips touch what the holding itself touches.
        val first = strip == 0
        val last = strip == count - 1
        if (northSouth) {
          val sides = trackSides.without(if (first) 0 else WEST).without(if (last) 0 else EAST)
          plots.add(Plot(childKey(key, strip + 3), from, minY, to, maxY, sides))
        } else {
          val sides = trackSides.without(if (first) 0 else SOUTH).without(if (last) 0 else NORTH)
          plots.add(Plot(childKey(key, strip + 3), minX, from, maxX, to, sides))
        }
        from = to
      }
    }

    private fun Int.with(side: Int, track: Boolean): Int {
      return if (track) this or side else this and side.inv()
    }

    private fun Int.without(side: Int): Int {
      return this and side.inv()
    }

    private fun childKey(key: Long, child: Int): Long {
      return key * 6_364_136_223_846_793_005L + 1_442_695_040_888_963_407L + child
    }
  }

  companion object {

    /** The ground within [reach] of [centre], cut up. The same cuts whenever the same settlement asks. */
    fun around(centre: Vec2d, reach: Double, roll: (Long, Long) -> Double): FieldQuilt {
      val minX = onGrid(centre.x - reach)
      val minY = onGrid(centre.y - reach)
      val maxX = onGrid(centre.x + reach)
      val maxY = onGrid(centre.y + reach)

      val cutter = Cutter(roll)
      cutter.cut(minX.toLong() * 73_856_093L xor minY.toLong() * 19_349_663L, minX, minY, maxX, maxY, 0)
      return FieldQuilt(cutter.plots, cutter.tracks)
    }

    private fun onGrid(metres: Double): Double {
      return floor(metres / GRID + 0.5) * GRID
    }

    private const val WEST = 1
    private const val EAST = 2
    private const val SOUTH = 4
    private const val NORTH = 8

    /** Metres every cut is a whole multiple of. */
    private const val GRID = 2.0

    /** Metres between the fields either side of a track, and either side of a hedge. */
    private const val TRACK = 8.0
    private const val HEDGE = 2.0

    /** Square metres a piece of ground is no longer cut below: somewhere between the two, by its own roll. */
    private const val SMALLEST_HOLDING = 6_000.0
    private const val LARGEST_HOLDING = 26_000.0

    /** Square metres of ground a cut must divide to be a track rather than a hedge. */
    private const val TRACK_AREA = 60_000.0

    /** Metres a piece is not cut narrower than. */
    private const val SHORTEST_SIDE = 44.0

    /** How much longer than wide a piece must be for the cut to go across it without asking the dice. */
    private const val NEAR_SQUARE = 1.25

    /** Where along a piece a cut may fall, as shares of its length. Never the middle by rule. */
    private const val CUT_FROM = 0.3
    private const val CUT_TO = 0.7

    /** Share of holdings left as one field. */
    private const val WHOLE_SHARE = 0.45

    /** Metres across a strip. */
    private const val NARROWEST_STRIP = 36.0
    private const val WIDEST_STRIP = 62.0

    /** How much wider the widest strip of a holding may be than the narrowest, as a share. */
    private const val UNEVEN = 0.6

    /** Square metres no field is cut smaller than: below it two neighbours would have ploughed as one. */
    private const val SMALLEST_FIELD = 4_000.0

    private const val SHORTEST_TRACK = 40.0

    /** Metres a track runs on with a field on one side only, to meet another track. */
    private const val LONGEST_GAP = 110.0

    /** Metres within which a track's end has met another track. */
    private const val MEETS = 6.0
    private const val ON_LINE = 0.01

    private const val HOLDING_SALT = 0x73L
    private const val WAY_SALT = 0x74L
    private const val CUT_SALT = 0x75L
    private const val STRIP_SALT = 0x76L
    private const val WHOLE_SALT = 0x77L
    private const val SHARE_SALT = 0x78L
  }
}
