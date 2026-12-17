package net.bestia.worldgen.civ

import net.bestia.worldgen.vector.ConvexPolygons
import net.bestia.worldgen.vector.Vec2d
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/**
 * Plots for one patch, laid as a ring along its streets.
 *
 * A plot exists because a street has room for it, and it faces that street. What the ring encloses is the
 * block's yards. The cutter before it cut the whole patch into pieces and gave each piece a plot wherever
 * it fell, so houses stood in the middle of a block at whatever angle their piece had, and none lined a street.
 */
internal object BlockFrontage {

  /**
   * @param setbackFor how far the building line stands back from each edge of the patch, by edge index.
   * @param rankFor rank of the street on each edge, which a plot takes from the edge it fronts.
   * @param placed every plot the town has laid so far. Two edges share a corner, and so do two patches.
   */
  fun of(
    patch: TownPatch,
    grain: QuarterGrain,
    frame: TownFrame,
    setbackFor: (edge: Int) -> Double,
    rankFor: (edge: Int) -> Int,
    distanceAt: (Vec2d) -> Double,
    /** The bend of the street on each edge, or null where it is straight. The row of plots follows it. */
    bendFor: (edge: Int) -> StreetBend?,
    /** Whether a street was built along each edge. A plot needs one to face. */
    streetOn: (edge: Int) -> Boolean,
    /** Whether an edge faces the market square. Its plots are the town's grandest and are laid first. */
    onSquare: (edge: Int) -> Boolean,
    minHalfFrontage: Double,
    minHalfDepth: Double,
    placed: LotIndex,
    salt: Long,
    roll: (Long, Long) -> Double
  ): List<Lot> {
    val polygon = patch.polygon
    val block = ConvexPolygons.clean(ConvexPolygons.inset(polygon) { edge -> setbackFor(edge) })
    if (block.size < 3) return emptyList()

    val out = ArrayList<Lot>()

    // The widest street first, so the plots at a corner face the street that matters more.
    val streetEdges = polygon.indices.filter { streetOn(it) }.sortedBy { if (onSquare(it)) -1 else rankFor(it) }
    for (edge in streetEdges) {
      val from = polygon[edge]
      val span = polygon[(edge + 1) % polygon.size] - from
      val length = span.length
      if (length < 1e-6) continue

      val along = span * (1.0 / length)
      val inwards = along.perpendicular().let { if ((it dot (patch.site - from)) < 0.0) -it else it }
      val grand = onSquare(edge)
      // The square's own rank, whatever traffic made of that side: what stands on the market is the best address.
      val rank = if (grand) 0 else rankFor(edge)
      val room = offGridRoom(along)
      val halfDepth = (if (grand) GRAND_DEPTH * 0.5 else (depthOf(grain) * 0.5).coerceAtLeast(minHalfDepth)) * room
      val line = from + inwards * setbackFor(edge)
      val bend = bendFor(edge)

      var at = 0.0
      var plot = 0L
      while (at < length) {
        val key = (salt * 31 + edge) * 1024 + plot++
        val single = (frontageOf(grain, roll(key, FRONTAGE_SALT)) * 0.5).coerceAtLeast(minHalfFrontage) * room
        // Two plots in one hand, here and there: room for a house larger than its neighbours.
        val joined = roll(key, JOINED_SALT) < JOINED_SHARE
        val halfFrontage = when {
          grand -> GRAND_FRONTAGE * 0.5 * room
          joined -> single * 2.0 + gapOf(grain) * 0.5
          else -> single
        }
        // On the square everything stands on one line: a market place is walled by its fronts.
        val back = if (grand) 0.0 else setBack(grain, roll(key, BACK_SALT), roll(key, BACK_DEPTH_SALT))
        val square = Lot(
          line + along * (at + halfFrontage) + inwards * (halfDepth + back),
          inwards, halfFrontage, halfDepth, rank, 0.0
        )
        val lot = onTheBend(square, bend, from, at + halfFrontage, along, inwards, distanceAt)

        // The block is tested with the plot where a straight street would put it: the block is the straight
        // patch set back, and a street that bows away from it takes its plots out past that edge with it.
        val stands = within(block, square, along) && frame.encloses(lot.centre) && frame.buildable(lot.centre) &&
          !placed.overlaps(lot)
        if (!stands) {
          at += RETRY_STEP
          continue
        }

        at += halfFrontage * 2.0 + gapOf(grain)
        // Rolled after the plot has taken its place, so an empty plot is a gap one house wide in the row.
        if (!grand && roll(key, EMPTY_SALT) < grain.emptyProb) continue
        placed.add(lot)
        out.add(lot)
      }
    }

    return out
  }

  /** [square] moved and turned to stand on the street's bend, [metres] along it from [from]. */
  private fun onTheBend(
    square: Lot,
    bend: StreetBend?,
    from: Vec2d,
    metres: Double,
    along: Vec2d,
    inwards: Vec2d,
    distanceAt: (Vec2d) -> Double
  ): Lot {
    if (bend == null) {
      return Lot(square.centre, inwards, square.halfFrontage, square.halfDepth, square.streetRank, distanceAt(square.centre))
    }

    val station = bend.at(from, metres)
    val turned = station.heading.perpendicular().let { if ((it dot inwards) < 0.0) -it else it }
    // Its distance behind the straight line, kept behind the bent one.
    val behind = (square.centre - (from + along * metres)) dot inwards
    val centre = station.point + turned * behind
    return Lot(centre, turned, square.halfFrontage, square.halfDepth, square.streetRank, distanceAt(centre))
  }

  /** Whether the whole plot lies in the block. A plot at a corner would otherwise reach across the next street. */
  private fun within(block: List<Vec2d>, lot: Lot, along: Vec2d): Boolean {
    for (side in doubleArrayOf(-1.0, 1.0)) {
      for (end in doubleArrayOf(-1.0, 1.0)) {
        val corner = lot.centre + along * (side * lot.halfFrontage) + lot.inwards * (end * lot.halfDepth)
        if (ConvexPolygons.signedDistance(block, corner) < -EDGE_SLACK) return false
      }
    }
    return true
  }

  /**
   * How much larger a plot on a street along [along] has to be, to hold the house a square street's plot holds.
   *
   * A house stands square to the world whatever its street does, so on a diagonal street it sits corner-on in
   * its plot and needs up to 1.4 times the room each way. Without it a diagonal street is a row of plots too
   * small for anything but a cottage, and half of them empty.
   */
  private fun offGridRoom(along: Vec2d): Double {
    val lesser = min(abs(along.x), abs(along.y))
    val greater = max(abs(along.x), abs(along.y))
    return greater + lesser * OFF_GRID_SHARE
  }

  /**
   * Width of one plot on the street.
   *
   * A plot is a little deeper than it is wide, and how unequal neighbours are is the quarter's own size chaos:
   * a slum's fronts differ by half, a cathedral close's hardly at all.
   */
  private fun frontageOf(grain: QuarterGrain, rolled: Double): Double {
    val even = sqrt(grain.minLotArea) * FRONT_TO_ROOT
    return (even * (1.0 + (rolled - 0.5) * grain.sizeChaos)).coerceIn(MIN_FRONTAGE, MAX_FRONTAGE)
  }

  private fun depthOf(grain: QuarterGrain): Double {
    return (sqrt(grain.minLotArea) / FRONT_TO_ROOT).coerceIn(MIN_DEPTH, MAX_DEPTH)
  }

  /**
   * How far behind the building line one plot stands.
   *
   * Most houses a step or two, which is enough that a row is not ruled. A few well back, with a path to the
   * door - more of them where the quarter is loose, hardly any where a street is a wall of fronts.
   */
  private fun setBack(grain: QuarterGrain, rolled: Double, depth: Double): Double {
    val wellBack = rolled < WELL_BACK_SHARE * (0.4 + grain.sizeChaos)
    return if (wellBack) STEP_BACK + depth * (WELL_BACK - STEP_BACK) else depth * STEP_BACK
  }

  /** Ground between two neighbours: room for a fence and a path to the yard, wider where plots are. */
  private fun gapOf(grain: QuarterGrain): Double {
    return MIN_GAP + sqrt(grain.minLotArea) * GAP_PER_ROOT
  }

  /** Frontage as a share of the square root of the quarter's plot area. Under one: plots are deeper than wide. */
  private const val FRONT_TO_ROOT = 0.85

  private const val MIN_FRONTAGE = 9.0
  private const val MAX_FRONTAGE = 22.0
  private const val MIN_DEPTH = 13.0
  private const val MAX_DEPTH = 27.0

  /**
   * Share of the corner-on overhang a plot makes room for. Not all of it: at the full 1.4 a diagonal street has
   * two thirds the houses of a square one, and the eye reads that as a poorer street rather than a turned one.
   */
  private const val OFF_GRID_SHARE = 0.6

  /** Metres a house may step behind the line, and the furthest one stands that has a path to its door. */
  private const val STEP_BACK = 2.0
  private const val WELL_BACK = 7.0

  /** Share of plots standing well back, in a quarter of middling size chaos. */
  private const val WELL_BACK_SHARE = 0.22

  /**
   * A plot on the market square, in metres: room for the largest hall, temple or inn the town can build.
   *
   * Reserved by size and place rather than by function. `Zoning` hands the market hall, the temples and the
   * halls to the most valuable plots first, and these are the most valuable plots.
   */
  private const val GRAND_FRONTAGE = 24.0
  private const val GRAND_DEPTH = 22.0

  private const val MIN_GAP = 1.0
  private const val GAP_PER_ROOT = 0.1

  /** How far along the street to look again after a plot did not fit. Metres. */
  private const val RETRY_STEP = 2.5

  /** A plot's front corners lie on the block's edge by construction, so the test has to forgive the rounding. */
  private const val EDGE_SLACK = 0.25

  private const val FRONTAGE_SALT = 0x74L
  private const val EMPTY_SALT = 0x75L
  private const val BACK_SALT = 0x76L
  private const val BACK_DEPTH_SALT = 0x77L
  private const val JOINED_SALT = 0x78L

  /** Share of plots that are two joined. */
  private const val JOINED_SHARE = 0.12
}
