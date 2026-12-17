package net.bestia.worldgen.civ

import net.bestia.worldgen.vector.Vec2d
import net.bestia.worldgen.voxel.BlockType
import kotlin.math.abs
import kotlin.math.pow
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin

/**
 * What a building is for.
 *
 * Ordinals are stored in a station channel, so this list may be *extended* freely but not reordered - the
 * same rule as [net.bestia.worldgen.bio.Biome]. Reordering would repurpose every stored building.
 */
enum class BuildingFunction(val label: String) {

  /** The stalls and the cross at the centre. Single storey, open sided. */
  MARKET("market"),

  TEMPLE("temple"),

  /** Guildhall, court, granary: whatever the settlement governs itself from. */
  CIVIC("civic"),

  /** Ground-floor trade with living space above, on a main street. */
  SHOP("shop"),

  /** A workshop. The noxious trades are zoned downwind and downstream; see [Zoning]. */
  CRAFT("craft"),

  WAREHOUSE("warehouse"),

  INN("inn"),

  RESIDENCE("residence"),

  /** Barn, byre, farmstead. Beyond the built-up edge. */
  FARM("farm"),

  /** A tower on the wall circuit, or a keep. */
  FORTIFICATION("fortification")
}

/** How a roof is shaped, which is most of what a building looks like from above. */
enum class RoofShape { FLAT, GABLE, HIP }

/**
 * One building, decided but not yet emitted.
 *
 * Everything here is a pure function of the lot, the settlement's history and a grammar seed, which is what
 * lets the same building be described by the world tier and materialised by a chunk without either storing
 * geometry - the marker carries these numbers and the materialiser rebuilds the walls from them.
 */
internal class Building(
  val centre: Vec2d,
  /** Unit direction of the long axis. */
  val bearing: Vec2d,
  val halfLength: Double,
  val halfWidth: Double,
  val function: BuildingFunction,
  val storeys: Int,
  val wall: WallMaterial,
  val roof: RoofMaterial,
  val roofShape: RoofShape,
  /** Elevation of the ground floor, in metres. Baked in so every chunk agrees where the floor is. */
  val floorElevation: Double,
  /**
   * Seed for whatever detail a shape grammar adds later: window rhythm, dormers, a stair.
   *
   * Stored now, before anything reads it, on the same argument as the base hash riding along in every chunk
   * message: it costs eight bytes, and adding it later would renumber every building in every stored world.
   */
  val grammarSeed: Long,
  /** Which way the door faces: towards the street the lot fronts. */
  val doorBearing: Vec2d,
  /** The prefab it is built from, or null for a fortification, which stays voxels. */
  val prefab: PlacedPrefab? = null
) {
  val storeyHeight: Double get() = STOREY_HEIGHT

  val eaveElevation: Double get() = floorElevation + storeys * STOREY_HEIGHT

  /** Whether the two footprints share ground. Separating axes, as in `LotIndex`. */
  fun overlaps(other: Building): Boolean {
    val axes = listOf(bearing, bearing.perpendicular(), other.bearing, other.bearing.perpendicular())
    for (axis in axes) {
      val gap = abs((other.centre - centre) dot axis)
      if (gap >= extentAlong(axis) + other.extentAlong(axis)) return false
    }
    return true
  }

  private fun extentAlong(axis: Vec2d): Double {
    return abs(halfLength * (bearing dot axis)) + abs(halfWidth * (bearing.perpendicular() dot axis))
  }

  companion object {
    /**
     * Floor-to-floor height in metres, and therefore the shortest a building can be.
     *
     * Was 2.6, which is a plausible pre-industrial storey and made the sixty-odd single-storey buildings of a
     * demo world - every market and every farmstead - 2.6 m tall, under a wall a player could not see over.
     * Three is the floor the world wants, and a storey is the only place to put it: a building carries a
     * storey *count* on the wire, not a height, so a minimum in metres would have to be re-derived by every
     * consumer. Mirrored by `BuildingProps` and `TownStructures`, which draw from the count.
     */
    const val STOREY_HEIGHT = 3.0

    /**
     * How much of its plot a building covers. The rest is yard, and the gap between neighbours.
     *
     * Here rather than in [Zoning] because a plot's minimum size is derived from it - `TownStage` divides the
     * smallest building it will accept by this to get the smallest plot it will cut.
     */
    const val FOOTPRINT_FILL = 0.90
  }
}

/**
 * Land value, and the functions that follow from it.
 *
 * The whole zoning model is one scalar and a sorted list, which is a smaller idea than it sounds and
 * produces most of what a real town's layout communicates: the market at the middle, the temple beside it,
 * the shops on the through street, the tanners downwind, the farms outside. What makes it work is that the
 * scalar is *not* just distance from the centre - a lot on a rank-0 street two hundred metres out is worth
 * more than one on a lane fifty metres out, which is why the high street exists.
 */
internal class Zoning(
  private val frame: TownFrame,
  private val population: Int,
  private val wealth: Double,
  private val cultureIndex: Int,
  private val coastal: Boolean,
  /** Direction the wind blows towards. Noxious trades go this way, so the smoke leaves town. */
  private val downwind: Vec2d,
  /** Direction water flows. Tanning and dyeing go this way, so the mess leaves too. */
  private val downstream: Vec2d,
  private val roll: (Long, Long) -> Double,
  private val rhythm: LotRhythm = LotRhythm.SURVEYED,
  /** The smallest building the settlement allows, which is what decides whether a farm can have a yard. */
  private val minBuildingWidth: Double = TownParams().minBuildingWidth,
  private val minBuildingDepth: Double = TownParams().minBuildingDepth
) {

  /**
   * Whether this plot can hold a farmhouse and a barn either side of a yard.
   *
   * Asked by both halves so they cannot disagree: a plot that fails this gets one building filling it, which
   * is what a farm on a plot too small to work from is.
   */
  private fun hasYard(lot: Lot): Boolean {
    fun buildable(frontage: Double, depth: Double): Boolean {
      return minOf(frontage, depth) >= minBuildingWidth && maxOf(frontage, depth) >= minBuildingDepth
    }

    return buildable(
      lot.halfFrontage * Building.FOOTPRINT_FILL * MAX_PLOT_FILL * 2.0,
      lot.halfDepth * Building.FOOTPRINT_FILL * FARMHOUSE_DEPTH * 2.0
    ) && buildable(
      lot.halfFrontage * BARN_HALF_FRONTAGE * 2.0,
      lot.halfDepth * BARN_HALF_DEPTH * 2.0
    )
  }

  fun valueOf(lot: Lot): Double {
    // Already normalised, and normalised against the street network rather than against a radius - so this is
    // "how far is the market on foot" rather than "how far is the middle of the disc". See [Lot.fromMarket].
    val central = 1.0 - lot.fromMarket
    val street = when (lot.streetRank) {
      0 -> 1.0
      1 -> 0.62
      2 -> 0.35
      else -> 0.2
    }
    // Multiplicative in neither and additive in both: a back lane by the market and a high street on the
    // edge should both be worth having, and a product would make each of them worthless.
    return central * 0.55 + street * 0.45
  }

  /**
   * Assigns a function to every lot, in descending order of land value.
   *
   * The market hall, the temples, the halls and the inns are not handed out here: see [landmarks].
   *
   * Quota-based rather than threshold-based, and that matters on a small settlement: a threshold like "land
   * value above 0.9 becomes a temple" gives a hamlet no temple and a city forty. Counting them out means a
   * village gets one and a city gets six, which is the shape the service-ratio model in
   * `net.bestia.worldgen.pop` also uses, and the two agree because they are the same idea.
   */
  fun assign(lots: List<Lot>, buildings: Int): List<BuildingFunction> {
    val order = lots.indices.sortedWith(
      compareByDescending<Int> { valueOf(lots[it]) }.thenBy { it }
    )
    val out = arrayOfNulls<BuildingFunction>(lots.size)

    // A share of the buildings the town will actually have, **not** of the plots available to it. Those are
    // different numbers whenever the layout offers more room than the population fills - which is the normal
    // case, and is the whole point of `maxBuildingsPerSettlement` - and taking the share over plots made the
    // trade quotas alone exceed the building budget. A nineteen-thousand-person city came out as 492 workshops,
    // 459 shops and **80 houses**: every quota was filled from the top of the land-value order and the
    // residences, which are what a town is mostly made of, were what the cap dropped off the bottom.
    val share = buildings.coerceAtLeast(1)
    var shops = (share * SHOP_SHARE * (0.6 + wealth)).toInt()
    var warehouses = if (coastal) (share * WAREHOUSE_SHARE).toInt() + 1 else 0
    var crafts = (share * CRAFT_SHARE * (0.7 + 0.6 * wealth)).toInt()

    for (index in order) {
      val lot = lots[index]

      // The far end of the streets is farmland whatever it is worth: a barn on the edge of a village is not a
      // devalued shop, it is a different kind of building.
      //
      // A *graph* threshold rather than a ring, which is the difference between farms at the outward tips of
      // whatever streets leave town and farms in an annulus drawn across them. On an elongated town the annulus
      // was plainly wrong: it cut the two ends of the high street into farmland while leaving the flanks urban.
      if (lot.fromMarket > FARM_REACH) {
        out[index] = BuildingFunction.FARM
        continue
      }

      out[index] = when {
        // A district, not a scatter: the noxious trades want to be together and downwind, so they are
        // placed by direction first and only then by what is left over.
        crafts > 0 && inNoxiousDistrict(lot) -> BuildingFunction.CRAFT.also { crafts-- }
        warehouses > 0 && lot.streetRank <= 1 -> BuildingFunction.WAREHOUSE.also { warehouses-- }
        shops > 0 && lot.streetRank <= 1 -> BuildingFunction.SHOP.also { shops-- }
        crafts > 0 -> BuildingFunction.CRAFT.also { crafts-- }
        else -> BuildingFunction.RESIDENCE
      }
    }

    return out.map { it ?: BuildingFunction.RESIDENCE }
  }

  /**
   * The buildings the town must have, the most wanted first: one of each kind before a second of any.
   *
   * The hall is where the post office is kept, so every settlement large enough for a post office has one.
   */
  fun landmarks(): List<BuildingFunction> {
    val markets = if (population >= MARKET_POPULATION) 1 else 0
    val temples = when {
      population >= 6_000 -> 3
      population >= 1_200 -> 2
      population >= 200 -> 1
      else -> 0
    }
    val halls = when {
      population >= 6_000 -> 4
      population >= HALL_POPULATION -> 2
      else -> 0
    }
    val inns = 1 + population / INN_POPULATION

    val counts = linkedMapOf(
      BuildingFunction.MARKET to markets,
      BuildingFunction.TEMPLE to temples,
      BuildingFunction.CIVIC to halls,
      BuildingFunction.INN to inns
    )

    return (1..counts.values.max()).flatMap { round -> counts.filterValues { it >= round }.keys }
  }

  /**
   * Whether a lot is in the quarter the tanners and smiths get.
   *
   * Downwind *or* downstream, within a wide arc, and not in the middle of town. Both directions rather
   * than one because they are different nuisances - smoke travels on the wind, effluent on the water - and
   * a settlement usually has to accept the two in different quarters. Players notice this without being
   * told, which is the whole reason it is worth the fifteen lines.
   */
  private fun inNoxiousDistrict(lot: Lot): Boolean {
    if (lot.fromMarket < NOXIOUS_INNER) return false

    val direction = (lot.centre - frame.centre).normalized()
    return angleBetween(direction, downwind) < NOXIOUS_ARC ||
        angleBetween(direction, downstream) < NOXIOUS_ARC
  }

  private fun angleBetween(a: Vec2d, b: Vec2d): Double =
    abs(atan2(a cross b, a dot b))

  /**
   * How much of its plot each kind of building takes, along the street and back into the block.
   *
   * Before this, function decided a building's orientation, its storeys, its walls and its roof, and never its
   * size - so a market hall, a temple and a labourer's cottage were the same box, and only the number of floors
   * told them apart from above. A town reads wrong when its public buildings are cottage-sized.
   *
   * **Capped at `1 / FOOTPRINT_FILL`**, which is the rule that keeps a building inside its own plot. That is not
   * cosmetic: `LotIndex.overlaps` is the *only* thing preventing two buildings occupying the same ground, it
   * separates *plots*, and nothing downstream would catch a building that had grown out of its own. Anything
   * genuinely larger has to get a larger plot instead - see the grand-plot pass in `TownStage`.
   */
  /**
   * How much of itself a building would have to give up to stand off square and still fit its plot.
   *
   * One where it already fits, which is every building in a surveyed town and every one on a plot with room
   * to spare. Below one the lean is dropped rather than paid for; see [buildingFor].
   */
  private fun skewFit(lot: Lot, size: Pair<Double, Double>, skew: Double): Double {
    if (skew == 0.0) return 1.0

    val along = lot.halfFrontage * Building.FOOTPRINT_FILL * size.first
    val into = lot.halfDepth * Building.FOOTPRINT_FILL * size.second
    val c = abs(cos(skew))
    val s = abs(sin(skew))

    return minOf(
      lot.halfFrontage / (along * c + into * s),
      lot.halfDepth / (along * s + into * c),
      1.0
    )
  }

  private fun footprintFor(function: BuildingFunction): Pair<Double, Double> = when (function) {
    // A cottage is the reference: full plot, ordinary yard behind it.
    BuildingFunction.RESIDENCE -> 1.0 to 1.0

    // A workshop needs floor space more than frontage - the yard is where the work happens.
    BuildingFunction.CRAFT -> 1.0 to MAX_PLOT_FILL

    // A shop wants a window on the street; an inn wants both, plus a yard for horses.
    BuildingFunction.SHOP -> 1.02 to MAX_PLOT_FILL
    BuildingFunction.INN -> 1.06 to MAX_PLOT_FILL

    // A farmhouse keeps the front of its plot and gives the back to the yard and the barn. See [outbuildingFor].
    BuildingFunction.FARM -> MAX_PLOT_FILL to FARMHOUSE_DEPTH

    // Everything public takes what it can get, and gets the rest from a grand plot.
    BuildingFunction.MARKET, BuildingFunction.TEMPLE, BuildingFunction.CIVIC, BuildingFunction.WAREHOUSE,
    BuildingFunction.FORTIFICATION -> MAX_PLOT_FILL to MAX_PLOT_FILL
  }

  /**
   * The barn across the yard from a farmhouse, or null for a building that is not a farm.
   *
   * A farmstead is not one building. It is a house at the road and a barn behind it with a yard between, and
   * the yard is the whole point - it is where the work happens and it is what tells a farm from a cottage at a
   * glance. Both stand inside the one plot, so neither can reach a neighbour that the plot index already kept
   * clear.
   *
   * Broadside to the yard rather than gable-on, which is the one orientation a barn has: it is entered from
   * the long side, by a cart.
   */
  fun outbuildingFor(lot: Lot, function: BuildingFunction, index: Int): Building? {
    if (function != BuildingFunction.FARM || !hasYard(lot)) return null

    val along = lot.inwards.perpendicular()
    val side = if (roll(index.toLong(), BARN_SIDE_SALT) < 0.5) 1.0 else -1.0
    val centre = lot.centre +
        lot.inwards * (lot.halfDepth * BARN_BACK) +
        along * (lot.halfFrontage * BARN_ASIDE * side)

    val boxed = Building(
      centre = centre,
      bearing = along,
      halfLength = lot.halfFrontage * BARN_HALF_FRONTAGE,
      halfWidth = lot.halfDepth * BARN_HALF_DEPTH,
      function = BuildingFunction.FARM,
      storeys = 1,
      // The cheapest thing anybody builds, whatever the farmhouse beside it is made of.
      wall = WallMaterial.TIMBER,
      roof = RoofMaterial.THATCH,
      roofShape = RoofShape.GABLE,
      floorElevation = frame.groundAt(centre),
      grammarSeed = (roll(index.toLong(), BARN_GRAMMAR_SALT) * (1L shl 40)).toLong(),
      // Onto the yard, which is the side a barn is worked from.
      doorBearing = -lot.inwards
    )

    // Its door onto the yard, which is towards the street, so it faces the way the farmhouse does.
    val barn = BuildingPrefabs.of(BARN_PREFAB)
    val halfFrontage = lot.halfFrontage * Building.FOOTPRINT_FILL
    if (!PlacedPrefab.fits(barn, lot.inwards, halfFrontage, lot.halfDepth * BARN_PREFAB_DEPTH)) return null

    // Centred across the plot: the fit is measured from its middle, and a barn as wide as the yard has no side to keep to.
    val behindTheYard = lot.centre + lot.inwards * (lot.halfDepth * BARN_BACK)

    return onPrefab(boxed, PlacedPrefab.near(barn, behindTheYard, lot.inwards))
  }

  /**
   * The building that goes on a lot: its footprint, height, materials and roof.
   *
   * The shape rule worth naming is the orientation. An ordinary dwelling stands *gable to the street* -
   * its long axis running back into the plot - because that is how you fit a household onto a narrow
   * frontage on an expensive street, and it is why a medieval street reads as a row of narrow gables
   * rather than a row of wide fronts. A temple or a market does the opposite: it wants to be seen, so its
   * long axis runs along the street.
   *
   * Every function but a fortification is then built from a prefab: the largest one that fits the footprint above,
   * turned to the world axis nearest the plot's own. Null when none fits, and the plot stays empty.
   */
  fun buildingFor(lot: Lot, function: BuildingFunction, index: Int): Building? {
    val broadFront = function == BuildingFunction.TEMPLE || function == BuildingFunction.MARKET ||
        function == BuildingFunction.CIVIC || function == BuildingFunction.WAREHOUSE

    // Applied to the plot's own axes, *before* the broad-front swap below. Getting that order wrong puts a
    // temple's along-the-street multiplier onto its depth, which is the one direction it does not want.
    val size = if (function == BuildingFunction.FARM && !hasYard(lot)) {
      MAX_PLOT_FILL to MAX_PLOT_FILL
    } else {
      footprintFor(function)
    }

    // Off square by the settlement's own rhythm. A civic front is not: the one building in a village that was
    // set out with a line is the one everybody had to agree on.
    //
    // Dropped where the plot has no slack for it, rather than shrinking the building to make room. A rotated
    // rectangle projects wider than the box it was cut from, and shrinking to fit takes a building that is
    // already at the smallest the settlement allows below it - so a plot that is full stands its building
    // square, which is also what a tight frontage looks like.
    val rolled = if (broadFront) 0.0 else (roll(index.toLong(), SKEW_SALT) - 0.5) * 2.0 * rhythm.bearingJitter
    val skew = if (skewFit(lot, size, rolled) < 1.0) 0.0 else rolled

    val alongStreet = lot.inwards.perpendicular()
    val bearing = (if (broadFront) alongStreet else lot.inwards).rotated(skew)

    val frontage = lot.halfFrontage * Building.FOOTPRINT_FILL * size.first
    val depth = lot.halfDepth * Building.FOOTPRINT_FILL * size.second
    val halfLength = if (broadFront) frontage else depth
    val halfWidth = if (broadFront) depth else frontage

    val prestige = when (function) {
      BuildingFunction.TEMPLE, BuildingFunction.CIVIC -> 1.0
      BuildingFunction.SHOP, BuildingFunction.INN -> 0.55
      BuildingFunction.WAREHOUSE -> 0.4
      BuildingFunction.MARKET -> 0.0
      BuildingFunction.FARM -> 0.0
      BuildingFunction.CRAFT, BuildingFunction.RESIDENCE, BuildingFunction.FORTIFICATION -> 0.2
    }

    val culture = Culture.byIndex(cultureIndex)
    val storeyed = culture.storeys + prestige + wealth * 1.2
    val storeys = when (function) {
      BuildingFunction.MARKET -> 1
      BuildingFunction.FARM -> 1

      BuildingFunction.TEMPLE, BuildingFunction.CIVIC, BuildingFunction.SHOP, BuildingFunction.CRAFT,
      BuildingFunction.WAREHOUSE, BuildingFunction.INN, BuildingFunction.RESIDENCE,
      BuildingFunction.FORTIFICATION ->
        (storeyed.toInt() +
            if (roll(index.toLong(), STOREY_SALT) < storeyed - storeyed.toInt()) 1 else 0)
          .coerceIn(1, MAX_STOREYS)
    }

    // Stone follows the culture, then wealth, then function. A temple is stone in a timber town, which is
    // exactly the signal a temple is for.
    //
    // The rolls and their thresholds are untouched from when these were block types; only what they select
    // changed. A building is an entity now, so its walls are an attribute rather than a material - see
    // [WallMaterial]. Keeping the arithmetic identical means a seed's towns are built of the same things they
    // were, which is the one part of this change that had no reason to move.
    val stoneChance = (culture.stoneShare * (0.5 + wealth) + prestige * 0.5).coerceIn(0.0, 1.0)
    val stone = roll(index.toLong(), STONE_SALT) < stoneChance
    val wall = when {
      function == BuildingFunction.FORTIFICATION -> WallMaterial.STONE
      stone -> WallMaterial.STONE
      culture.stoneShare < 0.2 -> WallMaterial.TIMBER
      else -> WallMaterial.PLASTER
    }

    val tiled = roll(index.toLong(), ROOF_SALT) < (wealth * 0.8 + prestige * 0.5)
    val roof = if (tiled) RoofMaterial.TILE else RoofMaterial.THATCH
    val roofShape = when {
      function == BuildingFunction.MARKET -> RoofShape.FLAT
      broadFront -> RoofShape.HIP
      else -> RoofShape.GABLE
    }

    // Set from the *front* of the plot rather than its centre, so a row of buildings on a slope steps with
    // the street instead of each one levelling to its own middle and leaving a jog between neighbours.
    val front = lot.centre - lot.inwards * lot.halfDepth
    val floor = frame.groundAt(front)

    // A farmhouse sits at the road and leaves the back of its plot to the yard; everything else is centred on
    // the plot it was cut. Pulled forward by exactly the depth it gave up, so it still meets the building line.
    val forward = if (function == BuildingFunction.FARM) {
      lot.inwards * -(lot.halfDepth - depth)
    } else {
      Vec2d.ZERO
    }

    val boxed = Building(
      centre = lot.centre + forward,
      bearing = bearing,
      halfLength = halfLength,
      halfWidth = halfWidth,
      function = function,
      storeys = storeys,
      wall = wall,
      roof = roof,
      roofShape = roofShape,
      floorElevation = floor,
      grammarSeed = (roll(index.toLong(), GRAMMAR_SALT) * (1L shl 40)).toLong(),
      doorBearing = -lot.inwards
    )
    if (function == BuildingFunction.FORTIFICATION) return boxed

    // The whole plot rather than the box above. A prefab is turned square to the world, and on a street at an angle a
    // square building fills a plot badly: the box left room for a house only up to about 25 degrees off the grid.
    // The plots' own gaps, and `TownStage` refusing a building that overlaps one already placed, keep neighbours
    // apart. A farmhouse keeps to the front half, leaving the back for the yard and the barn.
    val depthBudget = if (function == BuildingFunction.FARM && hasYard(lot)) {
      lot.halfDepth * FARMHOUSE_PREFAB_DEPTH
    } else {
      lot.halfDepth
    }
    val prefab = prefabFor(function, lot.inwards, lot.halfFrontage, depthBudget, storeys, index) ?: return null

    // At the front of its plot, as the box above was: a small house in the middle of a deep plot stands in its own
    // yard and off the row. A farmhouse was pulled forward already.
    val spare = if (function == BuildingFunction.FARM) {
      0.0
    } else {
      (lot.halfDepth - PlacedPrefab.halfDepthAlong(prefab, lot.inwards) - FRONT_YARD).coerceAtLeast(0.0)
    }

    return onPrefab(boxed, PlacedPrefab.near(prefab, boxed.centre - lot.inwards * spare, lot.inwards))
  }

  /**
   * A prefab of [function] that fits, the storeys nearest [storeys] among equals. A trade with no prefab that fits
   * keeps house in a dwelling that does.
   *
   * The largest that fits for a public building. A house, a shop or a workshop is any size the plot holds, the
   * larger the likelier: plots are much of a size, and a row of the largest house each holds is a row of one house.
   */
  private fun prefabFor(
    function: BuildingFunction,
    inwards: Vec2d,
    halfFrontage: Double,
    halfDepth: Double,
    storeys: Int,
    index: Int
  ): BuildingPrefab? {
    val mixed = function in MIXED_SIZES
    val chosen = fitting(BuildingPrefabs.forFunction(function), inwards, halfFrontage, halfDepth, storeys, index, mixed)
    if (chosen != null || function == BuildingFunction.RESIDENCE) return chosen

    return fitting(
      BuildingPrefabs.forFunction(BuildingFunction.RESIDENCE), inwards, halfFrontage, halfDepth, storeys, index, mixed
    )
  }

  private fun fitting(
    candidates: List<BuildingPrefab>,
    inwards: Vec2d,
    halfFrontage: Double,
    halfDepth: Double,
    storeys: Int,
    index: Int,
    mixed: Boolean
  ): BuildingPrefab? {
    val fitting = candidates.filter { PlacedPrefab.fits(it, inwards, halfFrontage, halfDepth) }
    if (fitting.isEmpty()) return null

    // A plain house always has more floor than an L in the same box, so size alone would never pick an L.
    val winged = fitting.filter { it.wings.isNotEmpty() }
    val wantsWings = winged.isNotEmpty() && roll(index.toLong(), PLAN_SALT) < WINGED_SHARE
    val pool = if (wantsWings) winged else fitting.filter { it.wings.isEmpty() }.ifEmpty { fitting }

    val largest = pool.maxOf { it.floorArea }
    // Not the smallest on a plot that holds far more: a hut on a double plot is an empty plot with a shed on it.
    val sizes = pool.map { it.floorArea }.filter { it >= largest * SMALLEST_SHARE }.distinct().sortedDescending()
    val leaning = roll(index.toLong(), SIZE_SALT).pow(LARGE_LEANING + wealth)
    val size = if (mixed) sizes[(leaning * sizes.size).toInt().coerceAtMost(sizes.size - 1)] else largest
    val best = pool.filter { it.floorArea == size }
    val nearest = best.minOf { abs(it.storeys - storeys) }
    val tied = best.filter { abs(it.storeys - storeys) == nearest }

    return tied[(roll(index.toLong(), PREFAB_SALT) * tied.size).toInt().coerceAtMost(tied.size - 1)]
  }

  /** [building] reshaped to the prefab it is built from: its footprint, storeys and door are the prefab's now. */
  private fun onPrefab(building: Building, placed: PlacedPrefab): Building {
    val prefab = placed.prefab
    val alongIsLong = prefab.width >= prefab.depth

    return Building(
      centre = placed.centre,
      bearing = if (alongIsLong) placed.along else placed.inwards,
      halfLength = maxOf(prefab.width, prefab.depth) / 2.0,
      halfWidth = minOf(prefab.width, prefab.depth) / 2.0,
      function = building.function,
      storeys = prefab.storeys,
      wall = building.wall,
      roof = building.roof,
      roofShape = building.roofShape,
      floorElevation = building.floorElevation,
      grammarSeed = building.grammarSeed,
      doorBearing = -placed.inwards,
      prefab = placed
    )
  }

  private companion object {
    /** Population at which a settlement has a market rather than a green. */
    const val MARKET_POPULATION = 400

    /** Residents per inn from population alone. Road traffic adds more; see the economy stage. */
    const val INN_POPULATION = 700

    /** Population at which a settlement keeps a post office and a bestia center, each in a hall of its own. */
    const val HALL_POPULATION = 180

    const val SHOP_SHARE = 0.16
    const val CRAFT_SHARE = 0.14
    const val WAREHOUSE_SHARE = 0.04

    /**
     * Normalised walking distance from the market beyond which every lot is a farmstead.
     *
     * The same 0.88 the ring used, and deliberately the same number: the change is what it is a fraction *of* -
     * the street network's own extent rather than the built radius - so the share of a town that farms is
     * unchanged and only its shape moves. Keeping the value makes the two comparable in `./gradlew :worldgen:town`.
     */
    const val FARM_REACH = 0.88

    /** Normalised walking distance from the market inside which no noxious trade is allowed. */
    const val NOXIOUS_INNER = 0.35

    /** Half-angle of the noxious quarter, in radians. About fifty degrees each side. */
    const val NOXIOUS_ARC = 0.9

    /**
     * The most of its plot any building may take, as a multiple of [Building.FOOTPRINT_FILL].
     *
     * `1 / FOOTPRINT_FILL` exactly: a building at this size fills its plot and not a millimetre more, which is
     * the boundary the plot-overlap test guarantees. See [footprintFor].
     */
    const val MAX_PLOT_FILL = 1.0 / Building.FOOTPRINT_FILL

    const val MAX_STOREYS = 4

    const val STOREY_SALT = 0x41L
    const val STONE_SALT = 0x42L
    const val ROOF_SALT = 0x43L
    const val GRAMMAR_SALT = 0x44L
    const val SKEW_SALT = 0x45L
    const val BARN_SIDE_SALT = 0x46L
    const val BARN_GRAMMAR_SALT = 0x47L

    /**
     * The farmstead, as shares of its plot: how deep the house is, and where the barn stands behind it.
     *
     * Chosen so the two cannot touch - the house reaches to 0.38 of the plot's depth from the front and the
     * barn starts at 0.24 past the middle - and so the barn stays inside the plot on the side it is offset
     * to. Both being inside the plot is what keeps a farmstead off its neighbours.
     */
    const val FARMHOUSE_DEPTH = 0.42
    const val BARN_BACK = 0.58
    const val BARN_ASIDE = 0.32
    const val BARN_HALF_FRONTAGE = 0.55
    const val BARN_HALF_DEPTH = 0.34

    // The room prefabs get on a farm plot: half the depth for the farmhouse, a little over a third for the barn.
    const val FARMHOUSE_PREFAB_DEPTH = 0.5
    const val BARN_PREFAB_DEPTH = 0.4
    const val BARN_PREFAB = 13
    const val PREFAB_SALT = 0x48L
    const val PLAN_SALT = 0x49L
    const val SIZE_SALT = 0x4AL

    /** The kinds of building that come in every size a plot holds. */
    val MIXED_SIZES = setOf(BuildingFunction.RESIDENCE, BuildingFunction.SHOP, BuildingFunction.CRAFT)

    /** Above one, the larger sizes are the likelier. A wealthy town adds to it. */
    const val LARGE_LEANING = 1.3

    /** The smallest house a plot may get, as a share of the largest it holds. */
    const val SMALLEST_SHARE = 0.25

    /** Metres between the front of a plot and the front wall of its house. */
    const val FRONT_YARD = 1.0

    /** How many of the lots that could hold an L or a T get one. Most houses on the reference plans are plain. */
    const val WINGED_SHARE = 0.3
  }
}

/** Station channels on a [net.bestia.worldgen.vector.FeatureKind.BUILDING] footprint. */
object BuildingChannels {

  /** Settlement this belongs to, joining to [SettlementChannels.INDEX]. -1 for an isolated building. */
  const val SETTLEMENT = "settlement"

  /** [BuildingFunction] ordinal. A category; read with `toInt()`. */
  const val FUNCTION = "function"

  const val STOREYS = "storeys"

  /** Elevation of the ground floor in metres. The one number the materialiser cannot rederive. */
  const val FLOOR_ELEVATION = "floor_elevation"

  /**
   * [WallMaterial] and [RoofMaterial] ordinals.
   *
   * These carried `BlockType` *ids* until buildings became props - ids rather than ordinals, because a block
   * id is permanent and an enum ordinal is not. Both enums are declared append-only for that same reason, so
   * the guarantee moved rather than went away.
   */
  const val WALL_MATERIAL = "wall_material"
  const val ROOF_MATERIAL = "roof_material"

  /** [RoofShape] ordinal. */
  const val ROOF_SHAPE = "roof_shape"

  /** Unit direction the door faces. Two channels because a station channel holds one number. */
  const val DOOR_X = "door_x"
  const val DOOR_Y = "door_y"

  /** Seed for the shape-grammar detail nothing generates yet. See [Building.grammarSeed]. */
  const val GRAMMAR_SEED = "grammar_seed"

  /**
   * The [PlacedPrefab]: its [BuildingPrefab.id], its quarter turns, and the world cell its own cell (0, 0) went to.
   * Absent on a fortification. The zone builds the walls from these, see its `BuildingPrefabCatalogue`.
   */
  const val PREFAB = "prefab"
  const val PREFAB_TURNS = "prefab_turns"
  const val PREFAB_ORIGIN_X = "prefab_origin_x"
  const val PREFAB_ORIGIN_Y = "prefab_origin_y"
}

/** Station channels on a [net.bestia.worldgen.vector.FeatureKind.TOWN_WALL] stretch. */
object WallChannels {
  const val SETTLEMENT = "settlement"

  /** Ground elevation at this station, so the wall follows the ground rather than floating. */
  const val BASE_ELEVATION = "base_elevation"

  /** Height above [BASE_ELEVATION] in metres. */
  const val HEIGHT = "height"

  /** Half the thickness in metres. */
  const val HALF_THICKNESS = "half_thickness"

  const val BLOCK = "block"

  /**
   * Which circuit this stretch belongs to: 0 is the outer wall, 1 the inner one.
   *
   * A city that outgrew its first wall has two, and they are different things - the outer one is the defence and
   * the inner one is the boundary of the old town. A consumer that could not tell them apart would have to guess
   * from the geometry, and `Invariants.checkWalledSettlementsHaveAGate` has to count gates *per circuit* rather
   * than per settlement or an inner wall with no way through it would pass.
   */
  const val CIRCUIT = "circuit"
}

/** Station channels on a [net.bestia.worldgen.vector.FeatureKind.GATE] marker. */
object GateChannels {
  const val SETTLEMENT = "settlement"
  const val WIDTH = "width"

  /** Unit direction through the gate, outward. */
  const val BEARING_X = "bearing_x"
  const val BEARING_Y = "bearing_y"
}
