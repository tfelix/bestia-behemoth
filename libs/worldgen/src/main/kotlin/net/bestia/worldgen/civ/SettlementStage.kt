package net.bestia.worldgen.civ

import kotlin.math.floor
import kotlin.math.hypot
import net.bestia.worldgen.bio.Biome
import net.bestia.worldgen.bio.BiomeStage
import net.bestia.worldgen.climate.ClimateStage
import net.bestia.worldgen.core.BaseHeightField
import net.bestia.worldgen.core.CellRegion
import net.bestia.worldgen.core.FeatureIds
import net.bestia.worldgen.core.FloatLayer
import net.bestia.worldgen.core.GenContext
import net.bestia.worldgen.core.GenRng
import net.bestia.worldgen.core.IntLayer
import net.bestia.worldgen.core.LayerId
import net.bestia.worldgen.core.Params
import net.bestia.worldgen.core.ParamsDigest
import net.bestia.worldgen.core.ParamsText
import net.bestia.worldgen.core.Resolution
import net.bestia.worldgen.core.Stage
import net.bestia.worldgen.core.StageId
import net.bestia.worldgen.core.StageOutput
import net.bestia.worldgen.core.StageResult
import net.bestia.worldgen.core.Parallel
import net.bestia.worldgen.core.StageScale
import net.bestia.worldgen.core.Timings
import net.bestia.worldgen.core.WorldWrap
import net.bestia.worldgen.fields.Grid
import net.bestia.worldgen.fields.Noise
import net.bestia.worldgen.geo.DetailParams
import net.bestia.worldgen.geo.ErosionStage
import net.bestia.worldgen.geo.WorldHeightField
import net.bestia.worldgen.hydro.HydrologyStage
import net.bestia.worldgen.resource.ResourceStage
import net.bestia.worldgen.vector.BlendMode
import net.bestia.worldgen.vector.FeatureId
import net.bestia.worldgen.vector.FeatureKind
import net.bestia.worldgen.vector.Intersections
import net.bestia.worldgen.vector.LinearFeatures
import net.bestia.worldgen.vector.MarkerFeature
import net.bestia.worldgen.vector.PointFeature
import net.bestia.worldgen.vector.PointMarker
import net.bestia.worldgen.vector.Polyline
import net.bestia.worldgen.vector.PolylineFeature
import net.bestia.worldgen.vector.Profiles
import net.bestia.worldgen.vector.RadialProfiles
import net.bestia.worldgen.vector.StationTable
import net.bestia.worldgen.vector.Vec2d
import net.bestia.worldgen.vector.VectorFeature
import net.bestia.worldgen.voxel.SurfaceSampler
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt

/** Tuning for [SettlementStage]. */
data class SettlementParams(

  /** The habitability terms are recomputed here; these must match the habitability stage's. */
  val habitability: HabitabilityParams = HabitabilityParams(),

  /** Square kilometres of world per city. Everything else is derived from the city count. */
  val areaPerCity: Double = 26_000.0,

  val townsPerCity: Double = 3.2,
  val villagesPerTown: Double = 2.8,
  val hamletsPerVillage: Double = 1.8,

  /** Habitability below which nobody settles at all, whatever the separation rules allow. */
  val minHabitability: Double = 0.30,

  /**
   * How much a network position is worth on top of raw habitability.
   *
   * Confluences, river mouths, harbours, mountain passes and biome boundaries are chokepoints and trade
   * junctions, and they produce real cities out of all proportion to how good the farmland is. Without this
   * term, placement puts everything on the best soil and the map has no reason for anywhere to be important.
   */
  val networkBonus: Double = 0.45,

  /** Station spacing along a road centerline, in metres. */
  val roadSpacing: Double = 60.0,

  /** Metres a settlement's grading may cut down, and fill up. */
  val maxCut: Double = 9.0,
  val maxFill: Double = 2.5,

  /**
   * Metres above a river's water line below which a settlement's grading may not cut the ground beside it.
   *
   * See `RadialProfiles.terrace`'s `cutFloor`. Half a metre is enough to keep a bank between the water and
   * the town's ground, and small enough not to read as a levee.
   */
  val riverFreeboard: Double = 0.5,

  /** Widest river a road will bridge. Anything wider needs a ferry, which is not a vector feature. */
  val maxBridgeSpan: Double = 260.0,

  /** How near the diagonal a river runs before its road decides which way the deck lies: see `BridgeLine.acrossFor`. */
  val bridgeDiagonal: Double = 0.5,

  /**
   * Grade a road holds to before the router starts paying to avoid it.
   *
   * About six and a half percent, which is where a loaded ox cart stops being able to keep going and the
   * drivers start double-teaming the hill. It is the number that decides whether a road goes over a shoulder
   * or round it, and it is charged per routing step - a kilometre cell at the ruling grade climbs sixty-five
   * metres, so it is generous rather than restrictive at the scale a route is found on.
   *
   * ### Measured, on the reference world
   *
   * Grade over a five hundred metre baseline, which is the scale the router decides at rather than the scale
   * the ground wobbles at, against total road mileage - the price of every detour:
   *
   * ```
   * penalty    length   p95    p99    max    over 0.15   over 0.10
   * off        123 km   0.20   0.31   0.42     9.4%        15.6%
   * this       183 km   0.13   0.18   0.41     3.0%         9.9%
   * doubled    311 km   0.10   0.14   0.27     0.7%         6.0%
   * ```
   *
   * The last row is the trap and is why this is not tuned harder. Halving the steep mileage again costs
   * two and a half times the road, and a network that takes two and a half times the direct route does not
   * read as careful - it reads as spaghetti. A real road detours tens of percent to avoid a hill, not
   * hundreds. Half the steep segments for half again the mileage is the trade this picks.
   */
  val roadRulingGrade: Double = 0.065,

  /** How hard the router charges the excess over [roadRulingGrade]. See [RouteFinder.gradeFactor]. */
  val roadGradePenalty: Double = 10.0,

  /** Longest detour, as a multiple of distance, that one steep step can justify. See [RouteFinder]. */
  val roadMaxGradeFactor: Double = 12.0,

  /**
   * How much wider than its tier's width a road gets where the way opens out, as a share of that width.
   *
   * Nobody surveyed these. A medieval road is a right of way that traffic wore rather than a cross-section
   * somebody specified, so it opens out where the ground allowed and pinches back where it did not, and an
   * unvarying ribbon is the single strongest tell that it was extruded along a spline. A fifth is enough to
   * read as a road that was used into existence and not enough to turn a track into a clearing.
   *
   * **One-sided, so the tier width is a floor rather than a midpoint.** A road that sometimes comes out
   * narrower than its class is a road whose class no longer means anything, and the narrow end is the end
   * that stops reading as a road at all. Widening only is also the truer direction: traffic went round the
   * mire, and what it left behind was wider than the way, never narrower.
   */
  val roadWidthVariation: Double = 0.22,

  /** Metres along the road between one width wobble and the next. */
  val roadWidthWavelength: Double = 260.0,

  /**
   * Terrain detail, forwarded from the same field `StandardWorld.assemble` hands the chunk tier.
   *
   * The two have to agree. A road's running surface is stamped with [BlendMode.REPLACE], so it is not a
   * request that the ground negotiates with - whatever height this stage decides, that is the height the
   * ground becomes for the width of the carriageway. Deciding it against a surface the chunk tier does not
   * build is how a track ends up at the bottom of an eighty metre slot; see `sampleElevation`.
   */
  val detail: DetailParams = DetailParams()
) : Params {

  init {
    // The divisor of the city count, and everything else is derived from that count, so zero empties the
    // world of people entirely rather than of cities only.
    require(areaPerCity > 0.0) { "areaPerCity must be positive, was $areaPerCity" }
    require(townsPerCity >= 0.0) { "townsPerCity must not be negative, was $townsPerCity" }
    require(villagesPerTown >= 0.0) { "villagesPerTown must not be negative, was $villagesPerTown" }
    require(hamletsPerVillage >= 0.0) { "hamletsPerVillage must not be negative, was $hamletsPerVillage" }
    require(minHabitability in 0.0..1.0) { "minHabitability must be in [0,1], was $minHabitability" }
    require(networkBonus >= 0.0) { "networkBonus must not be negative, was $networkBonus" }
    require(roadSpacing > 0.0) { "roadSpacing must be positive, was $roadSpacing" }
    require(maxCut >= 0.0) { "maxCut must not be negative, was $maxCut" }
    require(maxFill >= 0.0) { "maxFill must not be negative, was $maxFill" }
    require(riverFreeboard >= 0.0) { "riverFreeboard must not be negative, was $riverFreeboard" }
    require(maxBridgeSpan >= 0.0) { "maxBridgeSpan must not be negative, was $maxBridgeSpan" }
    require(bridgeDiagonal in 0.0..1.0) { "bridgeDiagonal must be a share, was $bridgeDiagonal" }
    require(roadRulingGrade > 0.0) { "roadRulingGrade must be positive, was $roadRulingGrade" }
    require(roadGradePenalty >= 0.0) { "roadGradePenalty must not be negative, was $roadGradePenalty" }
    require(roadMaxGradeFactor >= 1.0) { "roadMaxGradeFactor must be at least 1, was $roadMaxGradeFactor" }
    require(roadWidthVariation in 0.0..0.9) {
      "roadWidthVariation must be in [0,0.9], was $roadWidthVariation"
    }
    require(roadWidthWavelength > 0.0) {
      "roadWidthWavelength must be positive, was $roadWidthWavelength"
    }
  }

  /**
   * This, with any of [source]'s keys applied.
   *
   * [habitability] and [detail] are absent because `WorldParams.resolved` forwards them from the classes that
   * own them - letting a file set them here would create the second copy that forwarding exists to prevent.
   * Set `habitability.*` and `detail.*` instead.
   */
  fun overriddenBy(source: ParamsText.ParamsSource) = copy(
    areaPerCity = source.double("areaPerCity", areaPerCity),
    townsPerCity = source.double("townsPerCity", townsPerCity),
    villagesPerTown = source.double("villagesPerTown", villagesPerTown),
    hamletsPerVillage = source.double("hamletsPerVillage", hamletsPerVillage),
    minHabitability = source.double("minHabitability", minHabitability),
    networkBonus = source.double("networkBonus", networkBonus),
    roadSpacing = source.double("roadSpacing", roadSpacing),
    maxCut = source.double("maxCut", maxCut),
    maxFill = source.double("maxFill", maxFill),
    riverFreeboard = source.double("riverFreeboard", riverFreeboard),
    maxBridgeSpan = source.double("maxBridgeSpan", maxBridgeSpan),
    bridgeDiagonal = source.double("bridgeDiagonal", bridgeDiagonal),
    roadRulingGrade = source.double("roadRulingGrade", roadRulingGrade),
    roadGradePenalty = source.double("roadGradePenalty", roadGradePenalty),
    roadMaxGradeFactor = source.double("roadMaxGradeFactor", roadMaxGradeFactor),
    roadWidthVariation = source.double("roadWidthVariation", roadWidthVariation),
    roadWidthWavelength = source.double("roadWidthWavelength", roadWidthWavelength)
  )

  override fun digest() = ParamsDigest()
    .nested("habitability", habitability.digest().value)
    .put("areaPerCity", areaPerCity)
    .put("townsPerCity", townsPerCity)
    .put("villagesPerTown", villagesPerTown)
    .put("hamletsPerVillage", hamletsPerVillage)
    .put("minHabitability", minHabitability)
    .put("networkBonus", networkBonus)
    .put("roadSpacing", roadSpacing)
    .put("maxCut", maxCut)
    .put("maxFill", maxFill)
    .put("riverFreeboard", riverFreeboard)
    .put("maxBridgeSpan", maxBridgeSpan)
    .put("bridgeDiagonal", bridgeDiagonal)
    .put("roadRulingGrade", roadRulingGrade)
    .put("roadGradePenalty", roadGradePenalty)
    .put("roadMaxGradeFactor", roadMaxGradeFactor)
    .put("roadWidthVariation", roadWidthVariation)
    .put("roadWidthWavelength", roadWidthWavelength)
    .nested("detail", detail.digest().value)
}

/**
 * Stage 8: settlements, the trade network, and the roads that realise it.
 *
 * Placement is greedy over habitability with a minimum separation per tier, biased towards *network*
 * positions rather than only towards good land. Cities then get a culture chosen by scoring their own site
 * with each culture's weights - so a sheltered inlet founds a seafaring city and an ore field founds a
 * highland one, and no culture map has to be generated separately.
 *
 * Roads are the payoff of everything in the vector tier. They are routed with A* over the movement cost
 * field, pruned to a Gabriel graph so the network is sparse rather than complete, tiered by simulated
 * traffic, and then stamped exactly like a river channel - the same centerline, the same station table, the
 * same profile evaluation, a different cross section. That is what the architecture document means by
 * "roads reuse the vector machinery from step 2 with no new code".
 *
 * Road-river crossings are found as geometric intersections between the two sets of polylines and emitted as
 * [FeatureKind.BRIDGE] markers, so every chunk along a bridge agrees that it is there and where its
 * abutments are.
 */
class SettlementStage(
  override val resolution: Resolution = Resolution.KILOMETRE,
  private val params: SettlementParams = SettlementParams()
) : Stage {

  override val id = ID
  // 2: roads are routed on grade rather than on the isotropic cost field alone, are stamped against the
  // surface the chunk tier actually builds, and are the width of a road rather than of a footpath.
  // 3: roads carry their `RoadClass`, meander off the routed line, and a village spur ends on the trunk it
  // joins rather than at a cell centre beside it.
  // 7: a stretch two routes share is one road, and they part at a junction - see `RouteChains`.
  override val version = 7

  override val paramsVersion get() = GenRng.hash(
    params.digest().value, Culture.catalogueDigest(), SettlementTier.catalogueDigest(), RoadClass.catalogueDigest()
  )
  override val dependencies = listOf(
    ClimateStage.ID, ErosionStage.ID, HydrologyStage.ID, BiomeStage.ID,
    ResourceStage.ID, HabitabilityStage.ID
  )
  override val scale = StageScale.WORLD

  override val outputs = listOf(
    StageOutput.Vector(FeatureKind.SETTLEMENT),
    StageOutput.Vector(FeatureKind.SETTLEMENT_GRADING),
    StageOutput.Vector(FeatureKind.ROAD),
    StageOutput.Vector(FeatureKind.BRIDGE),
    StageOutput.Vector(FeatureKind.SEA_LANE)
  )

  /** A placed settlement, before it becomes features. */
  private class Site(
    val cell: Int,
    val position: Vec2d,
    val tier: SettlementTier,
    val culture: Culture,
    val habitability: Double,
    val elevation: Double,
    val population: Int,
    val foundingCause: FoundingCause
  ) {
    /** Filled in once placement order is final; see [SettlementChannels.INDEX]. */
    var index: Int = -1
  }

  override fun generate(ctx: GenContext, region: CellRegion): StageResult {
    val metres = region.resolution.metresPerCell
    val elevation = Grid.from(ctx.layers.float(LayerId.ELEVATION))
    val habitability = Grid.from(ctx.layers.float(LayerId.HABITABILITY))
    val movementCost = Grid.from(ctx.layers.float(LayerId.MOVEMENT_COST))
    val terms = Terms.read(ctx, region, params.habitability)

    val rivers = ctx.features.query(region.toWorld())
      .filterIsInstance<PolylineFeature>()
      .filter { it.kind == FeatureKind.RIVER_CHANNEL }
    val lakeId = ctx.layers.int(LayerId.LAKE_ID)
    val waterLevel = ctx.layers.float(LayerId.WATER_LEVEL)

    val foundingCause = IntArray(region.width * region.height)
    val siteScore = Timings.measure("settle.scoreSites") {
      scoreSites(ctx, region, habitability, terms, foundingCause)
    }
    val sites = Timings.measure("settle.place") {
      place(ctx, region, siteScore, terms, elevation, metres, foundingCause)
    }
    // Numbered after placement, so the index is the placement order - largest tier first, then by score.
    // Every downstream stage joins on this, so it has to be assigned in exactly one place.
    sites.forEachIndexed { i, site -> site.index = i }

    val nextId = FeatureIds.allocator(id)
    val features = ArrayList<VectorFeature>()

    for (site in sites) {
      features.add(settlementMarker(nextId(), site))
      features.add(gradingFor(nextId(), site, rivers, lakeId, waterLevel))
    }

    val ground = groundOf(ctx)
    val waterCost = Timings.measure("settle.waterCost") { waterCostField(ctx, region, terms, ground) }
    features.addAll(
      Timings.measure("settle.buildRoads") {
        buildRoads(ctx, region, sites, movementCost, waterCost, elevation, ground, rivers, terms, nextId)
      }
    )

    return StageResult(features = features)
  }

  /**
   * The surface a chunk will actually build, detail noise and all.
   *
   * Built exactly as `civ/TownStage.kt` and `hydro/PondStage.kt` build theirs, and for the same reason:
   * `StandardWorld.assemble` has not run, so `GeneratedWorld.base` does not exist yet, and the coarse
   * `ELEVATION` raster on its own is not the ground - it is the ground's kilometre average.
   *
   * This stage is the last of the three to get one, and it is the one that needed it most. A street already
   * went through `TownStage.Grading`, which reads this; a road between settlements read the raster by nearest
   * cell instead. See `sampleElevation` for what that cost.
   */
  private fun groundOf(ctx: GenContext): BaseHeightField = WorldHeightField(
    elevation = ctx.layers.float(LayerId.ELEVATION),
    hardness = ctx.layers.float(LayerId.ROCK_HARDNESS),
    seed = ctx.config.seed,
    seaLevel = ctx.config.seaLevel,
    params = params.detail
  )

  // --- Placement -------------------------------------------------------------------------------------

  /**
   * Habitability lifted by how good a *network position* each cell is.
   *
   * The five bonuses are the ones that historically decide where a city ends up rather than a village: a
   * confluence, a river mouth, a sheltered harbour, a mountain pass, and the boundary between two biomes -
   * because two biomes side by side means two things to trade.
   */
  private fun scoreSites(
    ctx: GenContext,
    region: CellRegion,
    habitability: Grid,
    terms: Terms,
    /** Filled with the [FoundingCause] ordinal that won each cell. Same indexing as the returned grid. */
    cause: IntArray
  ): Grid {
    val metres = region.resolution.metresPerCell
    val discharge = Grid.from(ctx.layers.float(LayerId.DISCHARGE))
    val elevation = Grid.from(ctx.layers.float(LayerId.ELEVATION))
    val biome = ctx.layers.int(LayerId.BIOME)

    val network = Grid(region.width, region.height)

    // Confluences and mouths come straight out of the river graph the hydrology stage already built - they
    // are explicit features, so there is nothing to detect.
    for (feature in ctx.features.query(region.toWorld())) {
      when (feature.kind) {
        FeatureKind.RIVER_CONFLUENCE -> stamp(
          network, region, feature.bbox.centerX, feature.bbox.centerY, CONFLUENCE_RANGE, 1.0,
          cause, FoundingCause.CONFLUENCE
        )
        FeatureKind.RIVER_CHANNEL -> {
          val river = feature as? PolylineFeature ?: continue
          // The mouth is the downstream end of a reach that finishes at the sea.
          val mouth = river.centerline.points.last()
          val cell = cellOf(region, mouth, metres) ?: continue
          if (!terms.submerged[cell] && discharge.data[cell] >= MOUTH_DISCHARGE) {
            stamp(network, region, mouth.x, mouth.y, MOUTH_RANGE, 0.9, cause, FoundingCause.RIVER_MOUTH)
          }
        }
        else -> Unit
      }
    }

    for (y in 0 until region.height) {
      for (x in 0 until region.width) {
        val i = y * region.width + x
        if (terms.submerged[i]) continue

        // A harbour is already a term of habitability; here it counts again as a *trade* position, which is
        // a different thing - a port with poor land is still worth founding.
        raise(network, cause, i, terms.harbour.data[i], FoundingCause.HARBOUR)

        // A pass: low ground with high ground on two opposing sides. The only way through a range, which is
        // why a fort or a market ends up on it.
        raise(network, cause, i, passQuality(elevation, x, y, metres), FoundingCause.PASS)

        // A biome boundary means two different products within a day's walk.
        if (isBiomeBoundary(biome, region, x, y)) {
          raise(network, cause, i, BIOME_EDGE_BONUS, FoundingCause.BIOME_EDGE)
        }
      }
    }

    val score = Grid(region.width, region.height)
    for (i in score.data.indices) {
      if (terms.submerged[i]) continue
      score.data[i] = habitability.data[i] * (1.0 + params.networkBonus * network.data[i])
    }

    return score
  }

  /**
   * Greedy selection, tier by tier from the largest down.
   *
   * A settlement must clear its own tier's separation from every settlement of that tier *or larger*. Smaller
   * places are free to cluster around a city, which is what villages do; two cities forty kilometres apart is
   * what does not happen.
   */
  private fun place(
    ctx: GenContext,
    region: CellRegion,
    score: Grid,
    terms: Terms,
    elevation: Grid,
    metres: Double,
    foundingCause: IntArray
  ): List<Site> {
    val bounds = region.toWorld()
    val areaSquareKm = bounds.width * bounds.height / 1_000_000.0
    // Deliberately *not* scaled by detailScale, unlike the terrain thresholds. Measured: scaling it takes a
    // 128 km world from 28 settlements to 216, which is one per 20 square kilometres of land - close enough to
    // the hamlet separation limit that the map becomes a single continuous suburb. Terrain wants to be denser on
    // a small world; the number of places worth walking to does not.
    val cityTarget = max(1, (areaSquareKm / params.areaPerCity).toInt())

    val targets = mapOf(
      SettlementTier.CITY to cityTarget,
      SettlementTier.TOWN to (cityTarget * params.townsPerCity).toInt(),
      SettlementTier.VILLAGE to (cityTarget * params.townsPerCity * params.villagesPerTown).toInt(),
      SettlementTier.HAMLET to
          (cityTarget * params.townsPerCity * params.villagesPerTown * params.hamletsPerVillage).toInt()
    )

    // Sorted once. Ties broken by cell index so the order is total and reproducible.
    val candidates = (0 until score.size)
      .filter { !terms.submerged[it] && score.data[it] >= params.minHabitability }
      .sortedWith(compareByDescending<Int> { score.data[it] }.thenBy { it })

    val placed = ArrayList<Site>()
    val rng = ctx.rng(POPULATION_STREAM)

    for (tier in SettlementTier.entries) {
      val target = targets.getValue(tier)
      if (target <= 0) continue

      val index = SeparationIndex(tier.separation)
      for (site in placed) {
        if (site.tier.ordinal <= tier.ordinal) index.add(site.position)
      }

      var count = 0
      for (cell in candidates) {
        if (count >= target) break

        val position = centreOf(region, cell, metres)
        if (!index.isClearOf(position, tier.separation)) continue

        val quality = score.data[cell].coerceIn(0.0, 1.0)
        val culture = Culture.ALL.maxByOrNull { terms.scoreAt(cell, it) } ?: Culture.AGRARIAN

        placed.add(
          Site(
            cell = cell,
            position = position,
            tier = tier,
            culture = culture,
            habitability = quality,
            elevation = elevation.data[cell],
            population = populationFor(tier, quality, rng),
            foundingCause = FoundingCause.entries[foundingCause[cell]]
          )
        )
        index.add(position)
        count++
      }
    }

    return placed
  }

  private fun populationFor(tier: SettlementTier, quality: Double, rng: GenRng): Int {
    val span = tier.maxPopulation - tier.minPopulation
    // Quality decides most of it, with enough jitter that two equally-sited towns are not twins.
    val fraction = (quality * 0.75 + rng.nextDouble() * 0.25).coerceIn(0.0, 1.0)
    return tier.minPopulation + (span * fraction).toInt()
  }

  /**
   * How much this cell looks like a mountain pass: low ground flanked by high ground on opposite sides.
   *
   * Checked along both axes and both diagonals. A saddle scores on one axis and not the other, which is
   * exactly what distinguishes it from a pit - a pit is enclosed on all four.
   */
  private fun passQuality(elevation: Grid, x: Int, y: Int, metresPerCell: Double): Double {
    val here = elevation[x, y]
    val reach = max(2, (3_000.0 / metresPerCell).toInt())
    var best = 0.0

    for (axis in 0 until 4) {
      val dx = PASS_DX[axis]
      val dy = PASS_DY[axis]
      val up = elevation[x + dx * reach, y + dy * reach] - here
      val down = elevation[x - dx * reach, y - dy * reach] - here
      if (up <= 0.0 || down <= 0.0) continue

      // The through direction has to be genuinely lower, or this is a valley floor rather than a pass.
      val across = min(up, down)
      val alongA = elevation[x + dy * reach, y - dx * reach] - here
      val alongB = elevation[x - dy * reach, y + dx * reach] - here
      if (alongA > across * 0.5 && alongB > across * 0.5) continue

      best = max(best, (across / PASS_RELIEF).coerceIn(0.0, 1.0))
    }

    return best
  }

  private fun isBiomeBoundary(
    biome: net.bestia.worldgen.core.IntLayer,
    region: CellRegion,
    x: Int,
    y: Int
  ): Boolean {
    val here = biome[region.minX + x, region.minY + y]
    for (d in 0 until 4) {
      val other = biome[region.minX + x + PASS_DX[d], region.minY + y + PASS_DY[d]]
      if (other != here && !Biome.entries[other].isWater && !Biome.entries[here].isWater) return true
    }
    return false
  }

  // --- Features ------------------------------------------------------------------------------------

  private fun settlementMarker(id: FeatureId, site: Site) = PointMarker(
    id = id,
    kind = FeatureKind.SETTLEMENT,
    position = site.position,
    attributes = StationTable.Builder(1)
      .channel(SettlementChannels.INDEX) { site.index.toDouble() }
      .channel(SettlementChannels.TIER) { site.tier.ordinal.toDouble() }
      .channel(SettlementChannels.CULTURE) { Culture.ALL.indexOf(site.culture).toDouble() }
      .channel(SettlementChannels.POPULATION) { site.population.toDouble() }
      .channel(SettlementChannels.HABITABILITY) { site.habitability }
      .channel(SettlementChannels.ELEVATION) { site.elevation }
      .channel(SettlementChannels.FOUNDING_CAUSE) { site.foundingCause.ordinal.toDouble() }
      .build()
  )

  /**
   * The terrain grading under a settlement: a soft terrace towards the site elevation.
   *
   * Asymmetric on purpose - it may cut a good deal and fill very little. Real earthworks cut more than they
   * fill, and more importantly a generous fill limit would let a riverside town raise the channel running
   * through it to street level, because grading is stamped after the river. Limiting fill to a couple of
   * metres leaves the channel intact while still levelling the ground the buildings stand on.
   *
   * The opposite case needs its own guard. [Site.elevation] is the kilometre raster at the centre cell, not
   * the detailed ground a river's bed was cut into, so it routinely sits *below* the water of a river crossing
   * the disc - Grimhold's by eight metres. The cut then lowered both banks under the water line and the river
   * materialised as a slab standing above the town. The cut floor is the highest water any river carries
   * inside the disc, plus [SettlementParams.riverFreeboard]: one number per disc rather than a local one, which
   * keeps the terrace continuous, and the price - a town below its river is levelled at bank height instead -
   * is the honest one. A lake counts like a river, for a site on its shore can lie just below its surface.
   */
  private fun gradingFor(
    id: FeatureId, site: Site, rivers: List<PolylineFeature>, lakeId: IntLayer, waterLevel: FloatLayer
  ): PointFeature {
    val radius = site.tier.footprintRadius
    val water = listOf(
      highestRiverWater(site.position, radius, rivers), highestLakeWater(site.position, radius, lakeId, waterLevel)
    ).filterNot { it.isNaN() }.maxOrNull()
    return PointFeature(
      id = id,
      kind = FeatureKind.SETTLEMENT_GRADING,
      center = site.position,
      radius = radius,
      profile = RadialProfiles.terrace(
        site.elevation, params.maxCut, params.maxFill,
        cutFloor = if (water == null) Double.NEGATIVE_INFINITY else water + params.riverFreeboard
      ),
      edgeFraction = 0.6,
      blend = BlendMode.REPLACE
    )
  }

  /**
   * The highest river water surface whose channel reaches inside a disc, or NaN where none does.
   *
   * Every station inside the disc, plus the centreline's nearest point to the centre: stations are sixty
   * metres apart and a hamlet's disc is a hundred and thirty across, so a river can cross one between two
   * stations and the nearest point is what catches it. Reach is the radius plus the channel's width, because
   * the grading cuts the bank beside the water as well as the ground the water stands on.
   */
  private fun highestRiverWater(center: Vec2d, radius: Double, rivers: List<PolylineFeature>): Double {
    var highest = Double.NaN
    for (river in rivers) {
      val stations = river.stations
      val water = runCatching { stations.channel(Profiles.CHANNEL_WATER_ELEVATION) }.getOrNull() ?: continue
      val width = stations.channel(Profiles.CHANNEL_WIDTH)
      val reach = radius + (0 until stations.stationCount).maxOf { stations.valueAt(width, it) }
      if (!river.bbox.expanded(reach).contains(center.x, center.y)) continue

      val nearest = river.centerline.project(center)
      if (nearest.distance <= radius + stations.sample(width, nearest.u)) {
        val surface = stations.sample(water, nearest.u)
        if (highest.isNaN() || surface > highest) highest = surface
      }
      for (station in 0 until stations.stationCount) {
        val at = river.centerline.pointAt(river.centerline.arcLengthAt(station))
        if (at.distanceTo(center) > radius + stations.valueAt(width, station)) continue
        val surface = stations.valueAt(water, station)
        if (highest.isNaN() || surface > highest) highest = surface
      }
    }
    return highest
  }

  /** The highest lake whose water may reach inside a disc, or NaN where none does. See [SurfaceSampler.lakeLevelAt]. */
  private fun highestLakeWater(center: Vec2d, radius: Double, lakeId: IntLayer, waterLevel: FloatLayer): Double {
    val metres = lakeId.region.resolution.metresPerCell
    val reach = radius + metres
    var highest = Double.NaN

    for (y in floor((center.y - reach) / metres).toInt()..floor((center.y + reach) / metres).toInt()) {
      for (x in floor((center.x - reach) / metres).toInt()..floor((center.x + reach) / metres).toInt()) {
        if (!lakeId.region.contains(x, y) || lakeId[x, y] == 0) continue

        // The water reaches a cell's length from the middle of a lake cell, along either axis.
        val offX = max(0.0, abs((x + 0.5) * metres - center.x) - metres)
        val offY = max(0.0, abs((y + 0.5) * metres - center.y) - metres)
        val level = waterLevel[x, y].toDouble()
        if (hypot(offX, offY) <= radius && (highest.isNaN() || level > highest)) highest = level
      }
    }
    return highest
  }

  // --- Roads ---------------------------------------------------------------------------------------

  /**
   * The trade network: which settlements are connected, by what route, and how busy it is.
   *
   * Only cities and towns take part in the *network*. Connecting every hamlet to every other would give a
   * world more road mileage than terrain, and none of it meaning anything - the Gabriel graph is quadratic in
   * what it is handed.
   *
   * A village still has to be reachable, so [buildTracks] adds one spur each afterwards: a lane from the
   * village to the nearest way already laid. That is linear rather than quadratic, it is what a village
   * actually had, and it is what `TownStage` lays the village's own street along.
   */
  private fun buildRoads(
    ctx: GenContext,
    region: CellRegion,
    sites: List<Site>,
    movementCost: Grid,
    waterCost: Grid,
    elevation: Grid,
    ground: BaseHeightField,
    rivers: List<PolylineFeature>,
    terms: Terms,
    nextId: () -> FeatureId
  ): List<VectorFeature> {
    val metres = region.resolution.metresPerCell
    val submerged = terms.submerged
    val nodes = sites.filter { it.tier == SettlementTier.CITY || it.tier == SettlementTier.TOWN }
    if (nodes.size < 2) return emptyList()

    val edges = gabrielEdges(nodes)
    if (edges.isEmpty()) return emptyList()

    // The elevation grid, not just the cost field: see `RouteFinder`'s note on why an isotropic cost cannot
    // tell contouring round a hill from climbing straight over it, and why a road needs it to.
    val finder = RouteFinder(
      cost = movementCost,
      metresPerCell = metres,
      elevation = elevation,
      rulingGrade = params.roadRulingGrade,
      gradePenalty = params.roadGradePenalty,
      maxGradeFactor = params.roadMaxGradeFactor
    )
    val routes = LinkedHashMap<Pair<Int, Int>, RouteFinder.Route>()

    // Pairs a road cannot serve, kept rather than dropped. Water is expensive in the movement cost field
    // rather than forbidden - a finite cost is what lets A* find a way *round* a lake - so a road will happily
    // run straight across an ocean when there is no land route at all, and the rejection below is what stops
    // it. The rejected pair is exactly the information a sea lane needs, and dropping it was the whole of
    // deviation 7.
    val overWater = ArrayList<Pair<Int, Int>>()

    /*
     * Every pair searched at once, then accepted or rejected in edge order.
     *
     * A* over the movement cost field is the second most expensive thing in the pipeline after town layout,
     * and each search is independent: `RouteFinder` holds only the cost grid and allocates its open set,
     * its closed set and its came-from array per call, so nothing crosses between them.
     *
     * The accept/reject pass stays serial and stays second. It is nearly free - one walk of a found path -
     * and doing it here rather than inside the search is what keeps `routes` and `overWater` in edge order
     * rather than completion order. `overWater` decides which pairs become sea lanes and `routes` is
     * iterated to emit features, so both orders reach the world.
     */
    val found = Parallel.map(edges.size) { i ->
      val (a, b) = edges[i]
      finder.route(nodes[a].cell, nodes[b].cell)
    }

    for (i in edges.indices) {
      val (a, b) = edges[i]
      val route = found[i]
      if (route == null || route.cells.any { submerged[it] }) {
        overWater.add(a to b)
        continue
      }

      routes[a to b] = route
    }

    // Sea routes go into the *same* map, so the trade network is one graph with two edge types and the traffic
    // model below needs no idea that some of its edges are wet. A pair reaches `buildSeaLanes` only after its
    // land route was rejected, so the two can never collide on a key.
    val lanes = buildSeaLanes(region, nodes, overWater, waterCost)
    routes.putAll(lanes.mapValues { it.value.route })

    if (routes.isEmpty()) return emptyList()

    val traffic = simulateTraffic(nodes, routes)
    val classes = classesOf(routes.filter { (pair, route) -> pair !in lanes && route.length >= 3 }, traffic)
    val out = ArrayList<VectorFeature>()

    for ((pair, lane) in lanes) {
      out.add(
        seaLaneMarker(
          nextId(), region, nodes, pair, lane, traffic[pair] ?: 0.0, ground, ctx.config.seaLevel,
          waterCost
        )
      )
    }

    // Cells the trunk network occupies, so a village's spur can aim at the nearest way rather than at a town.
    val onTheWay = HashSet<Int>()
    // The line each trunk finally took, so a spur can end *on* one: the cells above are only where to aim.
    val trunks = ArrayList<Polyline>()
    val wet = wetness(ctx, region, submerged, ground)

    val overland = routes.filter { (pair, route) -> pair !in lanes && route.length >= 3 }.entries.toList()

    // By stretch and not by route: where two routes go the same way they are one road. See `RouteChains`.
    for (chain in RouteChains.of(overland.map { it.value.cells })) {
      for (cell in chain.cells) onTheWay.add(cell)

      val points = chain.cells.map { centreOf(region, it, metres) }
      val raw = runCatching { Polyline(points) }.getOrNull() ?: continue

      // The busiest of the routes sharing it decides what the stretch is paved with.
      val roadClass = chain.routes.maxOf { classes.getValue(overland[it].key) }
      val id = nextId()
      // Corner cutting for the same reason rivers need it: an eight-direction cell path reads as a canal. Then
      // the meander, before the crossings are looked for, so the gaps and decks are cut into the line as built.
      val winding = meandered(raw.chaikin(ROAD_SMOOTHING).resample(params.roadSpacing), roadClass, id, sites, wet)
      val centerline = squaredToItsBridges(winding, riverCrossings(winding, rivers), wet)
      val crossings = riverCrossings(centerline, rivers)

      trunks.add(centerline)
      out.add(roadFeature(id, centerline, roadClass, ground, crossings))
      for (crossing in crossings) {
        if (!crossing.bridgeable) continue
        out.add(bridgeMarker(nextId(), centerline, crossing, roadClass, ground))
      }
    }

    out.addAll(buildTracks(region, sites, onTheWay, trunks, finder, submerged, wet, rivers, ground, nextId))

    return out
  }

  /**
   * One track per village: a lane from it to the nearest way already laid.
   *
   * Aimed at the nearest *cell* of the network rather than at the nearest town, which is both what a village
   * lane did and far the cheaper search - a village sits close to the way that serves it, so each of these is
   * a short A* beside the trunk routes' long ones.
   *
   * Emitted as a [RoadClass.TRAIL] and through the same [roadFeature] as a cobbled road, so a trail is a way
   * the chunk tier stamps, the nav graph routes over and `TownStage` can lay a village along. A village whose
   * trail cannot be found is left unconnected rather than given a straight line through a mountain.
   *
   * ### It ends on the trunk, not beside it
   *
   * The search ends at a trunk *cell*, and the trunk does not pass through that cell's centre: it was cut
   * round its corners and has since meandered. A spur that ran to the cell centre stopped up to a couple of
   * hundred metres short of the road it was meant to join, in open country. So the last cell is dropped and the
   * spur runs from the cell before it to the nearest point of the trunk as built - a T-junction on the road.
   *
   * A village too close for a search of three cells used to get no spur at all, which left `TownStage` to
   * invent an unconnected lane for it. It now gets a short straight one to the same nearest point, unless the
   * trunk already passes close enough for the village to sit on it.
   */
  private fun buildTracks(
    region: CellRegion,
    sites: List<Site>,
    onTheWay: Set<Int>,
    trunks: List<Polyline>,
    finder: RouteFinder,
    submerged: BooleanArray,
    wet: (Vec2d) -> Boolean,
    rivers: List<PolylineFeature>,
    ground: BaseHeightField,
    nextId: () -> FeatureId
  ): List<VectorFeature> {
    if (onTheWay.isEmpty() || trunks.isEmpty()) return emptyList()

    val metres = region.resolution.metresPerCell
    val offNetwork = sites.filter { it.tier == SettlementTier.VILLAGE || it.tier == SettlementTier.HAMLET }
    if (offNetwork.isEmpty()) return emptyList()

    val found = Parallel.map(offNetwork.size) { i ->
      finder.routeToAny(offNetwork[i].cell, onTheWay)
    }

    val out = ArrayList<VectorFeature>()

    fun lay(points: List<Vec2d>) {
      val raw = runCatching { Polyline(points) }.getOrNull() ?: return

      val id = nextId()
      val winding = meandered(raw.chaikin(ROAD_SMOOTHING).resample(params.roadSpacing), RoadClass.TRAIL, id, sites, wet)
      val centerline = squaredToItsBridges(winding, riverCrossings(winding, rivers), wet)
      val crossings = riverCrossings(centerline, rivers)
      out.add(roadFeature(id, centerline, RoadClass.TRAIL, ground, crossings))
      for (crossing in crossings) {
        if (!crossing.bridgeable) continue
        out.add(bridgeMarker(nextId(), centerline, crossing, RoadClass.TRAIL, ground))
      }
    }

    // Each spur without its last cell, which is the trunk's: see "It ends on the trunk" above.
    val spurs = ArrayList<IntArray>()
    for ((i, route) in found.withIndex()) {
      if (route == null) continue
      if (route.cells.any { submerged[it] }) continue

      val body = route.cells.copyOf(max(0, route.cells.size - 1))
      if (body.size < 2) {
        directSpur(region, offNetwork[i], trunks, wet)?.let { lay(it) }
        continue
      }
      spurs.add(body)
    }

    // Two villages up one valley share a trail and part where their ways do. See `RouteChains`.
    val reachesTrunk = spurs.map { it.last() }.toSet()
    val joined = HashSet<Int>()
    for (chain in RouteChains.of(spurs)) {
      val points = ArrayList(chain.cells.map { centreOf(region, it, metres) })
      // One stretch carries the trail on to the trunk, however many spurs came down to this cell.
      if (chain.cells.last() in reachesTrunk && joined.add(chain.cells.last())) {
        points.add(nearestOn(trunks, points.last()))
      }
      if (chain.cells.first() in reachesTrunk && joined.add(chain.cells.first())) {
        points.add(0, nearestOn(trunks, points.first()))
      }
      lay(points)
    }

    return out
  }

  /**
   * The lane of a village too close to the trunk to search for: straight to the nearest point of it. Null when
   * the village already sits on the trunk, or the straight line is too long or wet.
   */
  private fun directSpur(region: CellRegion, village: Site, trunks: List<Polyline>, wet: (Vec2d) -> Boolean): List<Vec2d>? {
    val end = nearestOn(trunks, village.position)
    val reach = village.position.distanceTo(end)
    if (reach < village.tier.footprintRadius * ON_THE_ROAD_SHARE) return null
    if (reach > region.resolution.metresPerCell * DIRECT_SPUR_CELLS) return null

    val steps = (reach / params.roadSpacing).toInt() + 1
    if ((0..steps).any { wet(village.position.lerp(end, it.toDouble() / steps)) }) return null

    return listOf(village.position, end)
  }

  /** The point nearest [from] on any of [lines]. */
  private fun nearestOn(lines: List<Polyline>, from: Vec2d): Vec2d {
    var best = lines[0].project(from)
    for (k in 1 until lines.size) {
      val line = lines[k]
      if (!line.bbox.expanded(best.distance).contains(from.x, from.y)) continue
      val candidate = line.project(from)
      if (candidate.distance < best.distance) best = candidate
    }
    return best.point
  }

  /**
   * Whether a point is no place for a road: below the sea, or in a cell the routing already called submerged.
   *
   * The cell test catches the middle of a lake; the height test catches the shore of a lake and of the sea at a
   * finer grain than a kilometre cell can.
   */
  private fun wetness(
    ctx: GenContext,
    region: CellRegion,
    submerged: BooleanArray,
    ground: BaseHeightField
  ): (Vec2d) -> Boolean {
    val metres = region.resolution.metresPerCell
    val lakeId = ctx.layers.int(LayerId.LAKE_ID)
    val waterLevel = ctx.layers.float(LayerId.WATER_LEVEL)
    return { p ->
      val cell = cellOf(region, p, metres)
      val standing = SurfaceSampler.standingWaterAt(lakeId, waterLevel, ctx.config.seaLevel, p.x, p.y)
      (cell != null && submerged[cell]) || sampleElevation(ground, p) < standing + DRY_MARGIN
    }
  }

  /**
   * The routed line, swung off course the way a road that was walked into existence is.
   *
   * ### Why the routed line is not good enough
   *
   * The router works on kilometre cells in eight directions, and two rounds of corner cutting only round the
   * corners: what is left is kilometres of dead straight road at 0, 45 and 90 degrees, which is the tell of a
   * survey rather than of a cart track. A medieval way went round the boulder, the boggy patch and the old
   * boundary oak, and the trace of all that is a line that swings gently from side to side and never runs
   * straight for long.
   *
   * ### What it is
   *
   * A lateral offset along the line's normal: one long swing ([RoadClass.meander]) plus a shorter one on top
   * ([RoadClass.wobble]), both smooth noise along the arc length seeded from the feature id - so two roads never
   * swing alike, and the shape is a pure function of the road. Large for a trail and almost nothing for a cobbled
   * road, which somebody paid to lay straight.
   *
   * The finer wiggle a player sees underfoot is not here: it is the tread wandering inside the flattened bed,
   * drawn per column by `voxel/RoadSurfaces`, which costs no vertices. The wavelengths here are long enough that
   * the sixty metre stations follow them.
   *
   * ### Where it holds back
   *
   * - **To nothing at both ends.** A trunk ends at a town's centre and a spur on its trunk, and both of those
   *   points are what something else joins on to.
   * - **To [IN_TOWN_SHARE] inside a settlement's footprint**, so a high street curves rather than wobbles.
   *   `TownStage` lays the street along this very line, so nothing has to be kept straight for it to follow.
   * - **Off the water.** A swing that would put a vertex below the sea or into a lake is halved, and dropped if
   *   that is still wet, so a road along a shore cannot be pushed into it.
   */
  private fun meandered(
    line: Polyline,
    roadClass: RoadClass,
    id: FeatureId,
    sites: List<Site>,
    wet: (Vec2d) -> Boolean
  ): Polyline {
    if (roadClass.meander <= 0.0 && roadClass.wobble <= 0.0) return line

    val swingSeed = GenRng.mix64(id.value xor MEANDER_SALT)
    val wobbleSeed = GenRng.mix64(swingSeed)
    val points = line.points
    val length = line.length

    val out = ArrayList<Vec2d>(points.size)
    for (i in points.indices) {
      val p = points[i]
      val s = line.arcLengthAt(i)

      val ends = PolylineFeature.smoothstep((min(s, length - s) / MEANDER_END_TAPER).coerceIn(0.0, 1.0))
      val share = ends * settledShare(p, sites)
      if (share <= 0.0) {
        out.add(p)
        continue
      }

      val swing = roadClass.meander * Noise.gradient2d(swingSeed, s / roadClass.meanderWavelength, LATTICE_OFFSET) +
          roadClass.wobble * Noise.gradient2d(wobbleSeed, s / roadClass.wobbleWavelength, LATTICE_OFFSET)

      // The normal of the chord through both neighbours rather than of either segment, so a vertex at a corner
      // is pushed along the bisector instead of along whichever leg it happened to be indexed with.
      val before = points[max(0, i - 1)]
      val after = points[min(points.size - 1, i + 1)]
      val normal = (after - before).normalized().perpendicular()

      val full = p + normal * (swing * share)
      val half = p + normal * (swing * share * 0.5)
      out.add(
        when {
          !wet(full) -> full
          !wet(half) -> half
          else -> p
        }
      )
    }

    return runCatching { Polyline(out) }.getOrDefault(line)
  }

  /**
   * How much of the meander a point keeps: all of it in open country, [IN_TOWN_SHARE] inside a settlement's
   * footprint, and a smooth ramp over [TOWN_FADE] metres between the two.
   */
  private fun settledShare(p: Vec2d, sites: List<Site>): Double {
    var share = 1.0
    for (site in sites) {
      val beyond = p.distanceTo(site.position) - site.tier.footprintRadius
      if (beyond >= TOWN_FADE) continue

      val t = PolylineFeature.smoothstep((beyond / TOWN_FADE).coerceIn(0.0, 1.0))
      share = min(share, IN_TOWN_SHARE + (1.0 - IN_TOWN_SHARE) * t)
    }
    return share
  }

  // --- Sea lanes -----------------------------------------------------------------------------------

  /** A sea lane before it becomes a feature: the water route and the two ports it runs between. */
  private class Lane(
    val route: RouteFinder.Route,
    val fromPort: Int,
    val toPort: Int
  )

  /**
   * The water cost field: cheap at sea, impassable on land and inside the ocean margin.
   *
   * A second cost grid rather than a variant of [LayerId.MOVEMENT_COST], because the two are the same shape and
   * opposite in content, and [RouteFinder] is already generic over any grid. Reusing the finder unchanged is
   * what makes this phase small.
   *
   * Three decisions in it.
   *
   * **Uniform at sea.** A ship's cost is the distance sailed, so the route that comes out is a geodesic over
   * open water - which is what a shipping lane is. Nothing here prefers shallow water or hugs a coast; a lane
   * that rounds a headland does so because the headland is in the way.
   *
   * **Lakes are not sea.** [Terms.submerged] is true of any standing water, lakes included, so using it alone
   * would let a "sea lane" run down the middle of an inland lake and out again. Only ocean cells are cheap.
   *
   * **The ocean margin is impassable**, which is the interesting one. The margin is the 2.5 km of forced deep
   * water that hides the wrap seam, and a lane routed through it is a road across the seam by another name -
   * a player following it would sail off one edge of the world and arrive at the other. Forbidding those cells
   * makes the invariant hold *by construction* rather than by a rejection test after the fact, which also means
   * a pair that can only be joined through the margin is simply left unconnected, correctly.
   *
   * **A sailable cell is wet at its centre on the detailed [ground]**, not only on the kilometre raster. A lane's
   * vertices are cell centres and its depth is read there, so a shallow shore cell the detail lifts above sea
   * level would put a port on the beach.
   */
  private fun waterCostField(ctx: GenContext, region: CellRegion, terms: Terms, ground: BaseHeightField): Grid {
    val lakeId = ctx.layers.int(LayerId.LAKE_ID)
    val wrap = WorldWrap(ctx.config)
    val metres = region.resolution.metresPerCell
    val grid = Grid(region.width, region.height)

    for (y in 0 until region.height) {
      for (x in 0 until region.width) {
        val i = y * region.width + x
        val ocean = terms.submerged[i] && lakeId[x + region.minX, y + region.minY] == 0

        val worldX = (region.minX + x + 0.5) * metres
        val worldY = (region.minY + y + 0.5) * metres
        val margin = wrap.isInOceanBorder(worldX, worldY)
        val sailable = ocean && !margin && ground.heightAt(worldX, worldY) < ctx.config.seaLevel

        grid.data[i] = if (sailable) SEA_COST else Terms.IMPASSABLE
      }
    }

    return grid
  }

  /**
   * A water route for every pair of settlements a road could not join.
   *
   * The endpoints are not the settlements themselves - they are on land, which this field treats as impassable -
   * but the nearest ocean cell to each, its *port*. A settlement with no sea within [PORT_HAUL_METRES] is
   * landlocked and takes no part.
   *
   * Lakes are not sea here, and measurement says that costs nothing: across forty worlds every land route
   * rejected for crossing water was blocked by **ocean cells only**, never by a lake. Navigable rivers as a
   * cheap trade-graph edge is a separate, still-unbuilt gap.
   */
  private fun buildSeaLanes(
    region: CellRegion,
    nodes: List<Site>,
    pairs: List<Pair<Int, Int>>,
    waterCost: Grid
  ): LinkedHashMap<Pair<Int, Int>, Lane> {
    val out = LinkedHashMap<Pair<Int, Int>, Lane>()
    if (pairs.isEmpty()) return out

    val metres = region.resolution.metresPerCell

    // `minimumCost` must be the field's actual floor or the A* heuristic stops being admissible and the route
    // stops being optimal. It is SEA_COST here rather than the finder's default of 1.0, and they happen to be
    // equal - stating it is what stops the two drifting apart.
    val finder = RouteFinder(waterCost, metres, minimumCost = SEA_COST)

    val ports = HashMap<Int, Int>()
    fun portOf(node: Int): Int? = ports.getOrPut(node) {
      nearestSailableCell(region, nodes[node].cell, waterCost) ?: -1
    }.takeIf { it >= 0 }

    for ((a, b) in pairs) {
      val from = portOf(a) ?: continue
      val to = portOf(b) ?: continue
      if (from == to) continue

      val route = finder.route(from, to) ?: continue

      // A route is only a lane if it stayed at sea the whole way. The cost field makes land finite-but-huge
      // for the same reason the land field does, so a "route" that crawls overland is possible in principle
      // and is not a shipping lane.
      if (route.cells.any { waterCost.data[it] >= Terms.IMPASSABLE }) continue
      if (route.length < MIN_LANE_CELLS) continue

      out[a to b] = Lane(route, from, to)
    }

    return out
  }

  /**
   * Pulls a cell path taut, so a lane across open water is straight instead of an L.
   *
   * **A* over a *uniform* cost field has no single shortest path**, and that is the whole problem. On land the
   * cost varies everywhere, so the cheapest route is unique and is the one that looks like a road. At sea every
   * cell costs the same, so a straight run and any monotone staircase with the same step counts cost exactly the
   * same, and which one comes back is decided by the order `D8` happens to list its neighbours in. Rendered, the
   * first lanes on seed 9 left one coast heading due south, turned ninety degrees in open water and ran due
   * east - which is the ruled hotspot chain and the rectangular coastline in a third form: *a shape produced by
   * an arbitrary tie-break looks like the tie-break*. Corner cutting cannot repair it, because there is nothing
   * wrong with the corners; the path itself is the wrong path.
   *
   * String-pulling fixes it properly. Walk from an anchor, advance while the straight line to the candidate is
   * all sailable, and keep the last vertex that was. A route over clear water collapses to a single segment -
   * which is what a shipping lane is - and one that has to round a headland keeps exactly the vertices the
   * headland forces.
   *
   * Conservative on purpose: it stops at the *first* blocked candidate rather than searching past it for a
   * farther clear one. Clearance is not monotone along a path around a concave coast, so scanning past a
   * blockage could pick a segment that leaves the water. Keeping a few needless vertices is free; a lane across
   * a peninsula is not.
   */
  private fun straighten(region: CellRegion, cells: IntArray, waterCost: Grid): IntArray {
    if (cells.size <= 2) return cells

    val out = ArrayList<Int>()
    out.add(cells.first())

    var anchor = 0
    while (anchor < cells.size - 1) {
      var furthest = anchor + 1
      var candidate = anchor + 2

      while (candidate < cells.size && isClearBetween(region, cells[anchor], cells[candidate], waterCost)) {
        furthest = candidate
        candidate++
      }

      out.add(cells[furthest])
      anchor = furthest
    }

    return out.toIntArray()
  }

  /** Whether every cell on the straight line between two cells is sailable. A supercover walk, not Bresenham. */
  private fun isClearBetween(region: CellRegion, from: Int, to: Int, waterCost: Grid): Boolean {
    val fromX = from % region.width
    val fromY = from / region.width
    val toX = to % region.width
    val toY = to / region.width

    // One sample per cell of the longer axis, plus a half-cell offset, so the walk cannot skip a diagonal
    // gap between two blocked cells - which a lane could otherwise thread.
    val steps = max(abs(toX - fromX), abs(toY - fromY)) * 2
    if (steps == 0) return waterCost.data[from] < Terms.IMPASSABLE

    for (step in 0..steps) {
      val t = step.toDouble() / steps
      val x = (fromX + (toX - fromX) * t).roundToInt()
      val y = (fromY + (toY - fromY) * t).roundToInt()
      if (x < 0 || y < 0 || x >= region.width || y >= region.height) return false
      if (waterCost.data[y * region.width + x] >= Terms.IMPASSABLE) return false
    }

    return true
  }

  /**
   * The nearest cell a ship could be in, searched outward from a settlement.
   *
   * A spiral over rings rather than a distance transform: there are a few dozen settlements and the answer is
   * usually two cells away, so building a full transform over the world to find it would cost more than the
   * whole of the rest of this pass.
   */
  private fun nearestSailableCell(region: CellRegion, from: Int, waterCost: Grid): Int? {
    val originX = from % region.width
    val originY = from / region.width
    val searchCells = (PORT_HAUL_METRES / region.resolution.metresPerCell).toInt().coerceAtLeast(1)

    for (radius in 1..searchCells) {
      var best = -1
      var bestDistance = Int.MAX_VALUE

      for (dy in -radius..radius) {
        for (dx in -radius..radius) {
          // Only the new ring each time round, so a nearer cell in an earlier ring always wins.
          if (max(abs(dx), abs(dy)) != radius) continue

          val x = originX + dx
          val y = originY + dy
          if (x < 0 || y < 0 || x >= region.width || y >= region.height) continue

          val cell = y * region.width + x
          if (waterCost.data[cell] >= Terms.IMPASSABLE) continue

          val distance = dx * dx + dy * dy
          if (distance < bestDistance) {
            bestDistance = distance
            best = cell
          }
        }
      }

      if (best >= 0) return best
    }

    return null
  }

  /**
   * The lane as a marker: the route smoothed into a polyline, with depth, traffic and its two ports on it.
   *
   * **Straightened, and deliberately not corner-cut** - the opposite treatment from a road, and both halves
   * matter. See [straighten] for why a uniform cost field makes the raw path arbitrary.
   *
   * Chaikin smoothing was applied on top at first and the sweep caught it: seed 702 put a lane on land. Corner
   * cutting moves vertices *inward*, so a lane rounding a headland has its corner cut into the headland - the
   * smoothing undoes exactly the constraint the straightening exists to enforce. A road can be corner-cut freely
   * because a road has no such constraint; it stamps a corridor wherever it goes. A lane must stay wet.
   *
   * Nothing is lost by dropping it. A taut path turns only where a coastline forces it, and a ship rounding a
   * cape genuinely does turn sharply there.
   *
   * Not resampled to a fixed spacing either. A lane has no cross-section that has to be sampled finely enough to
   * stamp, so a vertex per forced turn is enough to say where it goes and how deep it is, and a lane crossing an
   * ocean at road spacing would carry thousands of stations to describe a straight line.
   */
  private fun seaLaneMarker(
    id: FeatureId,
    region: CellRegion,
    nodes: List<Site>,
    pair: Pair<Int, Int>,
    lane: Lane,
    traffic: Double,
    ground: BaseHeightField,
    seaLevel: Double,
    waterCost: Grid
  ): MarkerFeature {
    val metres = region.resolution.metresPerCell
    val (a, b) = pair

    val taut = straighten(region, lane.route.cells, waterCost)
    val centerline = Polyline(taut.map { centreOf(region, it, metres) })

    val stationCount = centerline.vertexCount
    val depth = DoubleArray(stationCount) { station ->
      max(0.0, seaLevel - sampleElevation(ground, centerline.points[station]))
    }

    // Lower settlement index first, so "which two places" reads the same whichever end you sample from.
    val fromIndex = min(nodes[a].index, nodes[b].index).toDouble()
    val toIndex = max(nodes[a].index, nodes[b].index).toDouble()

    val stations = StationTable.Builder(stationCount)
      .channel(SeaLaneChannels.DEPTH, depth)
      .channel(SeaLaneChannels.TRAFFIC, DoubleArray(stationCount) { traffic })
      .channel(SeaLaneChannels.FROM_SETTLEMENT, DoubleArray(stationCount) { fromIndex })
      .channel(SeaLaneChannels.TO_SETTLEMENT, DoubleArray(stationCount) { toIndex })
      .build()

    return MarkerFeature(id = id, kind = FeatureKind.SEA_LANE, centerline = centerline, stations = stations)
  }

  /**
   * Gabriel graph: keep an edge only if no third settlement lies inside the circle having that edge as its
   * diameter.
   *
   * Without pruning, connecting every pair gives a complete graph - every city with a direct road to every
   * other, which is neither how road networks look nor how they were built. The Gabriel condition keeps
   * exactly the edges between places that are *mutually nearest* in the relevant sense, and produces the
   * sparse triangulated look of a real trunk network.
   */
  private fun gabrielEdges(nodes: List<Site>): List<Pair<Int, Int>> {
    val edges = ArrayList<Pair<Int, Int>>()

    for (a in nodes.indices) {
      for (b in a + 1 until nodes.size) {
        val midX = (nodes[a].position.x + nodes[b].position.x) * 0.5
        val midY = (nodes[a].position.y + nodes[b].position.y) * 0.5
        val radius = nodes[a].position.distanceTo(nodes[b].position) * 0.5
        val radiusSq = radius * radius

        var blocked = false
        for (c in nodes.indices) {
          if (c == a || c == b) continue
          val dx = nodes[c].position.x - midX
          val dy = nodes[c].position.y - midY
          if (dx * dx + dy * dy < radiusSq) {
            blocked = true
            break
          }
        }

        if (!blocked) edges.add(a to b)
      }
    }

    return edges
  }

  /**
   * Traffic on each edge, from a gravity model over shortest paths through the pruned network.
   *
   * Every pair of settlements trades in proportion to the product of their populations and against the cost
   * of getting between them, and that trade travels along the network. Summing it per edge is what makes some
   * roads highways and others tracks - and it makes the busy ones the ones that connect big places *through*
   * somewhere, which is how a market town becomes a city.
   */
  private fun simulateTraffic(
    nodes: List<Site>,
    routes: Map<Pair<Int, Int>, RouteFinder.Route>
  ): Map<Pair<Int, Int>, Double> {
    val n = nodes.size
    val distance = Array(n) { DoubleArray(n) { Double.MAX_VALUE / 4 } }
    val next = Array(n) { IntArray(n) { -1 } }

    for (i in 0 until n) {
      distance[i][i] = 0.0
      next[i][i] = i
    }
    for ((pair, route) in routes) {
      val (a, b) = pair
      distance[a][b] = route.cost
      distance[b][a] = route.cost
      next[a][b] = b
      next[b][a] = a
    }

    // Floyd-Warshall. A few dozen nodes, so the cubic cost is nothing, and it gives path reconstruction for
    // free - which is what the traffic accumulation needs.
    for (k in 0 until n) {
      for (i in 0 until n) {
        for (j in 0 until n) {
          val through = distance[i][k] + distance[k][j]
          if (through < distance[i][j]) {
            distance[i][j] = through
            next[i][j] = next[i][k]
          }
        }
      }
    }

    val traffic = HashMap<Pair<Int, Int>, Double>()
    for (i in 0 until n) {
      for (j in i + 1 until n) {
        if (next[i][j] < 0) continue
        val flow = nodes[i].population.toDouble() * nodes[j].population /
            (1_000_000.0 * max(1.0, distance[i][j] / 1_000.0))

        var at = i
        var guard = 0
        while (at != j && guard++ < n) {
          val step = next[at][j]
          if (step < 0) break
          val key = if (at < step) at to step else step to at
          if (key in routes) traffic[key] = (traffic[key] ?: 0.0) + flow
          at = step
        }
      }
    }

    return traffic
  }

  /**
   * The class each trunk earns: the busiest [COBBLED_SHARE] of the network's length is cobbled, and every other
   * trunk is a dirt road. Trails are the village spurs, which [buildTracks] lays on its own.
   *
   * ### By rank, not by a traffic threshold
   *
   * This was two thresholds on `simulateTraffic`'s number, 4 and 30, and measured on the civilisation test world
   * they made sixteen of eighteen trunks a track and none a highway - the gravity model divides by a million and
   * by the distance, so its scale moves with population and with how far apart the cities stand, and a fixed
   * threshold means something different in every world. Ranking by traffic and cutting at a share of the length
   * is the argument `StreetTraffic` makes for a town's streets, made for a country's roads: the same fraction of
   * the network is paved wherever it is, and it is always the fraction that carries the most.
   *
   * And no trunk is a trail. A way between two towns is a road somebody keeps up, however little it carries; a
   * trail is the lane out to a village.
   */
  private fun classesOf(
    trunks: Map<Pair<Int, Int>, RouteFinder.Route>,
    traffic: Map<Pair<Int, Int>, Double>
  ): Map<Pair<Int, Int>, RoadClass> {
    val total = trunks.values.sumOf { it.length }.toDouble()
    val out = HashMap<Pair<Int, Int>, RoadClass>()
    var walked = 0.0

    // Ties broken by the pair, so the classes do not depend on map iteration order.
    for ((pair, route) in trunks.entries.sortedWith(
      compareByDescending<Map.Entry<Pair<Int, Int>, RouteFinder.Route>> { traffic[it.key] ?: 0.0 }
        .thenBy { it.key.first }
        .thenBy { it.key.second }
    )) {
      out[pair] = if (walked < total * COBBLED_SHARE) RoadClass.COBBLED else RoadClass.DIRT_ROAD
      walked += route.length
    }

    return out
  }

  /**
   * Where a road crosses a river, and how wide the channel is there.
   *
   * Crossings wider than the bridging limit are dropped rather than bridged: a five hundred metre river needs
   * a ferry, and pretending a road spans it would put a causeway across a major waterway.
   */
  private fun riverCrossings(
    road: Polyline,
    rivers: List<PolylineFeature>
  ): List<Crossing> {
    val out = ArrayList<Crossing>()


    for (river in rivers) {
      if (!road.bbox.intersects(river.bbox)) continue

      val widthChannel = runCatching { river.stations.channel(Profiles.CHANNEL_WIDTH) }.getOrNull() ?: continue
      val depthChannel = runCatching { river.stations.channel(Profiles.CHANNEL_DEPTH) }.getOrNull() ?: continue

      for (hit in Intersections.of(road, river.centerline)) {
        val u = river.centerline.stationParamAt(hit.sB)
        val span = river.stations.sample(widthChannel, u)

        // A river too wide to bridge is still a river the road must not pave over. This used to `continue`,
        // dropping the crossing entirely - which skipped the *gap* as well as the deck, so the carriageway
        // ran straight across the channel and dammed it. The two are separate things, and only the deck
        // depends on the span: the gap says "the road stops at the water here", which is as true of a ferry
        // as of a bridge.
        //
        // Latent rather than new. It needs a road to meet a channel wider than `maxBridgeSpan`, which no
        // seed in the suite produced until an unrelated change to the erosion solver moved the terrain by
        // a few bits and one road in the reference world found a wide one.
        out.add(
          Crossing(
            roadArcLength = hit.sA,
            point = hit.point,
            channelWidth = span,
            channelDepth = river.stations.sample(depthChannel, u),
            downstream = river.centerline.tangentAt(hit.sB),
            halfGap = halfGapAlong(road.tangentAt(hit.sA), river.centerline.tangentAt(hit.sB), span),
            bridgeable = span <= params.maxBridgeSpan
          )
        )
      }
    }

    return out.sortedBy { it.roadArcLength }
  }

  /**
   * Half the stretch of road that must stay clear of a channel [width] metres wide, measured along the road.
   *
   * A road that meets the river at a slant is over water for longer than the river is wide.
   */
  private fun halfGapAlong(road: Vec2d, river: Vec2d, width: Double): Double {
    val squareness = abs(road.x * river.y - road.y * river.x).coerceAtLeast(FLATTEST_CROSSING)
    return (width * 0.5 + BRIDGE_GAP) / squareness
  }

  /**
   * [road] bent so that it crosses each river it bridges along a grid axis. See [BridgeLine] for why.
   *
   * The bend is as long as there is room for: shorter at the road's end or with the next crossing near. Where
   * not even the shortest fits the road keeps its line, and meets a deck that lies along the grid all the same.
   */
  private fun squaredToItsBridges(road: Polyline, crossings: List<Crossing>, wet: (Vec2d) -> Boolean): Polyline {
    val points = ArrayList<Vec2d>(road.vertexCount)
    var vertex = 0
    var taken = 0.0

    for (crossing in crossings) {
      if (!crossing.bridgeable) continue

      val at = crossing.roadArcLength
      val bearing = BridgeLine.acrossFor(crossing.downstream, road.tangentAt(at), params.bridgeDiagonal)
      val halfDeck = halfGapAlong(bearing, crossing.downstream, crossing.channelWidth) + BRIDGE_RAMP
      val others = crossings.filter { it !== crossing }

      val turned = BRIDGE_APPROACHES
        .map { halfDeck + max(it, halfDeck * it / BRIDGE_APPROACHES.first()) }
        .filter { turn -> at - turn > taken && at + turn < road.length && others.none { abs(it.roadArcLength - at) <= turn } }
        .firstNotNullOfOrNull { turn -> turnOnto(road, crossing, bearing, halfDeck, turn, wet) }
        ?: continue

      val start = at - turned.reach
      val end = at + turned.reach
      while (vertex < road.vertexCount && road.arcLengthAt(vertex) < start - STATION_SLACK) {
        points.add(road.points[vertex++])
      }
      points.addAll(turned.line.points)

      while (vertex < road.vertexCount && road.arcLengthAt(vertex) <= end + STATION_SLACK) vertex++
      taken = end
    }

    if (points.isEmpty()) return road

    while (vertex < road.vertexCount) points.add(road.points[vertex++])
    return Polyline(points)
  }

  /** A stretch of road bent onto a bridge: [reach] metres of the old road either side of the crossing. */
  private class Turned(val line: Polyline, val reach: Double)

  /**
   * The road from [reach] metres before the crossing to as far after it, bent onto a deck along [bearing].
   *
   * Null where the bend would take the road into a lake or the sea that it kept out of before.
   */
  private fun turnOnto(
    road: Polyline,
    crossing: Crossing,
    bearing: Vec2d,
    halfDeck: Double,
    reach: Double,
    wet: (Vec2d) -> Boolean
  ): Turned? {
    val start = crossing.roadArcLength - reach
    val end = crossing.roadArcLength + reach
    val from = road.pointAt(start)
    val to = road.pointAt(end)
    val onto = BridgeLine.approach(from, road.tangentAt(start), crossing.point - bearing * halfDeck, bearing)
    val off = BridgeLine.approach(to, -road.tangentAt(end), crossing.point + bearing * halfDeck, -bearing).reversed()
    val line = Polyline(listOf(from) + onto + off + to)

    // Along the whole turn and not at its corners only: every crossing gets stations of its own later, and
    // those fall between the corners. Against the road as it was, because a river that leaves a lake is
    // crossed in a cell the kilometre grid already calls water.
    val steps = max(1, (line.length / WET_STEP).toInt())
    val wetNow = (0..steps).any { wet(line.pointAt(line.length * it / steps)) }
    val wetBefore = (0..steps).any { wet(road.pointAt(start + (end - start) * it / steps)) }
    return if (wetNow && !wetBefore) null else Turned(line, reach)
  }

  private class Crossing(
    val roadArcLength: Double,
    val point: Vec2d,
    val channelWidth: Double,
    val channelDepth: Double,
    /** The way the river flows at the crossing. */
    val downstream: Vec2d,
    /** Metres of road either side of the crossing that carry no carriageway. */
    val halfGap: Double,
    /** Whether a deck belongs here. A wider channel gets the gap without one - a ferry, not a bridge. */
    val bridgeable: Boolean
  )

  /**
   * The road as a stamped feature, with a gap at every bridged crossing.
   *
   * The gap is the point. A road is stamped with [BlendMode.REPLACE] and at a higher priority than the river,
   * so without it the carriageway would overwrite the channel and dam the river at every crossing. Setting
   * the corridor half-width to zero over the channel leaves the water flowing and the road interrupted -
   * which is a ford, and is what a crossing without a deck actually is. The deck itself is a voxel structure
   * rather than a heightfield one, because a heightfield has one height per column and cannot express a
   * surface with air beneath it; the [FeatureKind.BRIDGE] marker records where it goes.
   */
  private fun roadFeature(
    id: FeatureId,
    centerline: Polyline,
    roadClass: RoadClass,
    ground: BaseHeightField,
    crossings: List<Crossing>
  ): PolylineFeature {
    // Both the carriageway *and* the shoulder have to go to zero over a crossing. Zeroing only the carriageway
    // is not enough and is a subtle trap: the corridor half-width that decides whether the feature evaluates at
    // all is the sum of the two, so a road with no carriageway and a six metre shoulder still stamps - and the
    // shoulder profile eases from the road surface at the centreline, which is exactly the channel-filling this
    // gap exists to prevent.
    //
    // Width is sampled per station and interpolated between them, so a gap narrower than the station spacing
    // can fall entirely between two stations: every sample says "not in the gap", the interpolated width never
    // reaches zero, and the road dams the river anyway. So each crossing gets stations of its own - one at the
    // water, one at either end of the gap and one where the road is whole again - and the gap can be as tight
    // as the channel. It used to be widened to three station spacings instead, which made every bridge 180 m
    // long whatever it crossed.
    val line = withStationsAt(
      centerline,
      crossings.flatMap { crossing ->
        val at = crossing.roadArcLength
        val whole = crossing.halfGap + BRIDGE_RAMP
        listOf(at - whole, at - crossing.halfGap, at, at + crossing.halfGap, at + whole)
      }
    )

    fun inGap(s: Double) = crossings.any { abs(s - it.roadArcLength) <= it.halfGap + STATION_SLACK }

    /*
     * How wide the way is here, as a share of its tier's nominal width.
     *
     * One smooth noise field along the arc length, sampled off the lattice row so it is a genuine curve
     * rather than the zero line gradient noise carries at integer coordinates. Seeded from the feature id, so
     * two roads never wear the same pattern, and a pure function of arc length, so the width a chunk computes
     * for a column does not depend on which chunk asked - the same seam guarantee the river banks keep.
     *
     * The carriageway and the verge take the *same* factor rather than one each. A way that opens out opens
     * out entire: separate fields would give a road that is widest where its verge is narrowest, which is a
     * shape nothing produces.
     */
    val seed = GenRng.mix64(id.value)
    fun widthShare(s: Double) = 1.0 + params.roadWidthVariation *
        (0.5 + 0.5 * Noise.gradient2d(seed, s / params.roadWidthWavelength, LATTICE_OFFSET))
          .coerceIn(0.0, 1.0)

    return LinearFeatures.road(
      id = id,
      centerline = line,
      stationSpacing = params.roadSpacing,
      surfaceElevation = { s -> sampleElevation(ground, line.pointAt(s)) },
      // Below zero rather than zero: the spline between two zeroed stations comes out a rounding error above
      // it, and any corridor above zero is a road.
      halfWidth = { s -> if (inGap(s)) -GAP_SINK else roadClass.halfWidth * widthShare(s) },
      shoulder = { s -> if (inGap(s)) -GAP_SINK else roadClass.shoulder * widthShare(s) },
      endTaper = roadClass.shoulder * 2.0,
      // The caller already resampled, and the crossings above were found on *that* line. Letting the
      // feature resample again would give it a centerline the crossings were not measured against.
      preResampled = true,
      roadClass = roadClass.ordinal
    )
  }

  /**
   * [line] with a vertex, and so a station, at each of [arcLengths]. Its shape does not change.
   *
   * One already within [STATION_SLACK] of a vertex is left out: two stations on one spot make a segment with no
   * direction.
   */
  private fun withStationsAt(line: Polyline, arcLengths: List<Double>): Polyline {
    val wanted = arcLengths.filter { it > 0.0 && it < line.length }.sorted()
    if (wanted.isEmpty()) return line

    val points = ArrayList<Vec2d>(line.vertexCount + wanted.size)
    var next = 0
    var last = Double.NEGATIVE_INFINITY

    fun addUpTo(limit: Double) {
      while (next < wanted.size && wanted[next] < limit - STATION_SLACK) {
        if (wanted[next] > last + STATION_SLACK) {
          points.add(line.pointAt(wanted[next]))
          last = wanted[next]
        }
        next++
      }
      // Whatever is left within the slack of the vertex is the vertex.
      while (next < wanted.size && wanted[next] <= limit + STATION_SLACK) next++
    }

    for (vertex in 0 until line.vertexCount) {
      addUpTo(line.arcLengthAt(vertex))
      points.add(line.points[vertex])
      last = line.arcLengthAt(vertex)
    }

    return Polyline(points)
  }

  private fun bridgeMarker(
    id: FeatureId,
    road: Polyline,
    crossing: Crossing,
    roadClass: RoadClass,
    ground: BaseHeightField
  ): PointMarker {
    // Along the grid whatever the road does: the road was bent onto this line where there was room, and where
    // there was none the deck still has to be one a player could have built.
    val bearing = BridgeLine.acrossFor(crossing.downstream, road.tangentAt(crossing.roadArcLength), params.bridgeDiagonal)
    val alongDeck = halfGapAlong(bearing, crossing.downstream, crossing.channelWidth)
    val halfSpan = max(alongDeck, crossing.halfGap) + BRIDGE_RAMP
    val deck = sampleElevation(ground, crossing.point) + BRIDGE_CLEARANCE

    return PointMarker(
      id = id,
      kind = FeatureKind.BRIDGE,
      position = crossing.point,
      attributes = StationTable.Builder(1)
        .channel(BridgeChannels.DECK_ELEVATION) { deck }
        // Out to where the road is whole again: a deck that ends with the gap meets a carriageway still
        // narrowing to nothing.
        .channel(BridgeChannels.SPAN) { halfSpan * 2.0 }
        .channel(BridgeChannels.HALF_WIDTH) { roadClass.halfWidth }
        // Stored rather than recomputed, so that a chunk laying the deck needs only the marker.
        .channel(BridgeChannels.BEARING_X) { bearing.x }
        .channel(BridgeChannels.BEARING_Y) { bearing.y }
        .build()
    )
  }

  // --- Helpers -------------------------------------------------------------------------------------

  /**
   * Ground elevation at a world position, on the surface a chunk will build.
   *
   * ### What this used to be, and what it cost
   *
   * A **nearest-cell** read of the kilometre `ELEVATION` raster, defended on the grounds that the station
   * spline interpolates the result anyway and interpolating twice would smooth the road off the ground it is
   * supposed to follow. The reasoning does not survive contact with what the ground actually is: the chunk
   * tier builds `WorldHeightField`, which is the **bicubic** of that raster plus sub-cell detail. Nearest
   * cell is not the un-smoothed version of that surface, it is a different surface - one flat kilometre step
   * per cell - and the gap between them is half a cell of horizontal offset times the local gradient.
   *
   * Measured on the reference world before this changed: 39% of stamped road stations sat more than 10 m off
   * the ground, 16% more than 30 m, the 5th and 95th percentiles at -42 m and +51 m, and the extremes at
   * -260 m and +239 m. Because a road is stamped with [BlendMode.REPLACE], every one of those is not an error
   * the terrain absorbs but an instruction it obeys - so a three-metre track came out as an eighty-metre slot
   * with vertical walls, and somewhere in that world a road stood on a two-hundred-and-sixty-metre pillar.
   *
   * The split of that gap is the part worth keeping: the kilometre quantisation ran -262 m to +235 m, and the
   * sub-cell detail noise it was allegedly protecting the profile from ran -3.7 m to +15.2 m. It was the
   * larger error by a factor of twenty.
   */
  private fun sampleElevation(ground: BaseHeightField, point: Vec2d): Double =
    ground.heightAt(point.x, point.y)

  private fun cellOf(region: CellRegion, position: Vec2d, metres: Double): Int? {
    val x = (position.x / metres).toInt() - region.minX
    val y = (position.y / metres).toInt() - region.minY
    if (x < 0 || y < 0 || x >= region.width || y >= region.height) return null
    return y * region.width + x
  }

  private fun centreOf(region: CellRegion, cell: Int, metres: Double) = Vec2d(
    (region.minX + cell % region.width + 0.5) * metres,
    (region.minY + cell / region.width + 0.5) * metres
  )

  /**
   * Takes [value] for cell [i] if it beats what is there, and records [reason] when it does.
   *
   * One function rather than a `max` and an assignment at each of the five bonuses, because the two have to
   * move together: a cell whose value came from the harbour and whose reason says "pass" is worse than no
   * reason at all, and nothing downstream could detect it.
   */
  private fun raise(network: Grid, cause: IntArray, i: Int, value: Double, reason: FoundingCause) {
    if (value <= network.data[i]) return
    network.data[i] = value
    cause[i] = reason.ordinal
  }

  /** Raises every cell within [radius] of a world position, falling off to nothing at the edge. */
  private fun stamp(
    grid: Grid,
    region: CellRegion,
    worldX: Double,
    worldY: Double,
    radius: Double,
    value: Double,
    cause: IntArray,
    reason: FoundingCause
  ) {
    val metres = region.resolution.metresPerCell
    val cells = (radius / metres).toInt() + 1
    val cx = (worldX / metres).toInt() - region.minX
    val cy = (worldY / metres).toInt() - region.minY

    for (y in max(0, cy - cells)..min(region.height - 1, cy + cells)) {
      for (x in max(0, cx - cells)..min(region.width - 1, cx + cells)) {
        val dx = (x - cx) * metres
        val dy = (y - cy) * metres
        val distance = sqrt(dx * dx + dy * dy)
        if (distance > radius) continue

        val i = y * region.width + x
        raise(grid, cause, i, value * (1.0 - distance / radius), reason)
      }
    }
  }

  companion object {
    val ID = StageId("settlements")

    private const val POPULATION_STREAM = 1L

    private const val WET_STEP = 2.0

    /** Metres of road a bridge's approach bends over: the first that fits. A longer deck takes a longer bend. */
    private val BRIDGE_APPROACHES = listOf(30.0, 15.0, 6.0)

    /** Metres over which a road narrows to nothing before a crossing. The deck covers them. */
    private const val BRIDGE_RAMP = 4.0

    /** Metres below zero a road's width is held at inside a gap. */
    private const val GAP_SINK = 0.25

    /** Arc lengths nearer than this are one station. Metres. */
    private const val STATION_SLACK = 0.05

    /** Sine of the flattest angle a crossing is measured at: 20 degrees. Flatter, and the gap would have no end. */
    private const val FLATTEST_CROSSING = 0.34

    private const val ROAD_SMOOTHING = 2

    /**
     * Which lattice row the road's width wobble is read off.
     *
     * Gradient noise is exactly zero at integer coordinates, so a one-dimensional walk along `y = 0` samples
     * the one line of the field that carries no signal and every road comes out its nominal width. Half a cell
     * is the furthest from that line it is possible to be.
     */
    private const val LATTICE_OFFSET = 0.5

    /**
     * Per-metre cost of open water, and therefore the floor of the water cost field.
     *
     * It has to be handed to [RouteFinder] as its `minimumCost` as well: the A* heuristic multiplies straight
     * line distance by it, and a value above the field's true floor makes the heuristic inadmissible and the
     * route no longer optimal. Equal to the finder's own default, which is exactly why it is worth naming -
     * a default that happens to match is one that stops matching silently.
     */
    private const val SEA_COST = 1.0

    /**
     * How far a settlement's goods will travel overland to reach a quay, in metres.
     *
     * **Three cells was the first value and it produced no lanes at all, on any of forty worlds.** The pairs a
     * road cannot join turn out to be inland cities either side of a bay - measured, their nearest water sits
     * 1 to 32 cells away with a median around seven - because placement follows farmland and fresh water, not
     * the coast. A three kilometre search found water for none of them, so every rejected pair was rejected a
     * second time and the whole feature was dead. That is the failure this module has form for: a subsystem
     * that is complete, tested and never once reached.
     *
     * Twenty kilometres is a day's cart haul, which is the real constraint - an inland city ships through the
     * nearest anchorage and the road network carries its goods there. In metres rather than cells so it means
     * the same thing at any resolution, and deliberately **not** scaled by `detailScale`: how far an ox will
     * pull a wagon is not a property of how big the world is. That is the same argument that keeps settlement
     * density unscaled.
     */
    private const val PORT_HAUL_METRES = 20_000.0

    /**
     * Fewest cells a water route may have and still be a lane.
     *
     * Two ports a couple of cells apart are on the same stretch of coast, and a "shipping route" between them
     * is a beach walk. The land route between such a pair was rejected for some other reason.
     */
    private const val MIN_LANE_CELLS = 6

    /** Metres of clear road either side of a channel before the deck begins. The abutments. */
    private const val BRIDGE_GAP = 4.0

    /** Metres the deck sits above the local ground, so there is room for water to pass under it. */
    private const val BRIDGE_CLEARANCE = 3.0

    private const val CONFLUENCE_RANGE = 4_000.0
    private const val MOUTH_RANGE = 6_000.0
    private const val MOUTH_DISCHARGE = 30.0
    private const val BIOME_EDGE_BONUS = 0.35

    /** Relief across a saddle at which it counts as a fully fledged pass, in metres. */
    private const val PASS_RELIEF = 320.0

    /**
     * Share of the trunk network's length, busiest first, that is cobbled. See `classesOf`.
     *
     * A fifth: enough that the main ways between the cities are paved, few enough that paving still means the
     * road everybody uses rather than the road there happens to be.
     */
    private const val COBBLED_SHARE = 0.2

    /** Salted into the feature id for the meander, so it does not swing in step with the width wobble. */
    private const val MEANDER_SALT = 0x6d65616e646572L

    /** Metres over which the meander fades out at each end of a road. See `meandered`. */
    private const val MEANDER_END_TAPER = 250.0

    /** Share of the meander a road keeps inside a settlement's footprint, so a high street curves gently. */
    private const val IN_TOWN_SHARE = 0.4

    /** Metres beyond a settlement's footprint over which the meander comes back to full. */
    private const val TOWN_FADE = 300.0

    /** Metres above the sea a meandered vertex must stay. A road on the strand would be awash at every tide. */
    private const val DRY_MARGIN = 0.5

    /**
     * Share of a village's footprint radius within which a trunk counts as running through it, so it needs no
     * spur. Half, because that is how close `RoadsideVillage` looks for a road to lay the village along.
     */
    private const val ON_THE_ROAD_SHARE = 0.5

    /** Longest straight spur, in cells, for a village too close to the trunk for a search. */
    private const val DIRECT_SPUR_CELLS = 3.0

    /** East, north, north-east, north-west: two axes and two diagonals. */
    private val PASS_DX = intArrayOf(1, 0, 1, 1)
    private val PASS_DY = intArrayOf(0, 1, 1, -1)
  }
}

/**
 * A bucket grid for minimum-separation tests.
 *
 * Placement scans a quarter of a million candidate cells and rejects most of them for being too close to
 * something already placed. Testing each against every placed settlement is quadratic in a loop that is
 * already the longest in the stage; bucketing at the separation distance makes it a nine-bucket look-up.
 */
private class SeparationIndex(private val bucketMetres: Double) {

  private val buckets = HashMap<Long, ArrayList<Vec2d>>()

  fun add(position: Vec2d) {
    buckets.getOrPut(keyOf(position.x, position.y)) { ArrayList() }.add(position)
  }

  fun isClearOf(position: Vec2d, minDistance: Double): Boolean {
    val minSq = minDistance * minDistance
    val bx = Math.floor(position.x / bucketMetres).toLong()
    val by = Math.floor(position.y / bucketMetres).toLong()

    for (dy in -1..1) {
      for (dx in -1..1) {
        val bucket = buckets[key(bx + dx, by + dy)] ?: continue
        for (other in bucket) {
          if (other.distanceSquaredTo(position) < minSq) return false
        }
      }
    }

    return true
  }

  private fun keyOf(x: Double, y: Double) =
    key(Math.floor(x / bucketMetres).toLong(), Math.floor(y / bucketMetres).toLong())

  private fun key(bx: Long, by: Long) = (bx shl 32) or (by and 0xFFFFFFFFL)
}

/** Station channel names on a [FeatureKind.BRIDGE] marker. */
/**
 * Per-vertex attributes of a [FeatureKind.SEA_LANE].
 *
 * The two endpoint channels hold **settlement indices**, not [FeatureId]s, for the reason the KDoc on
 * [FeatureKind.SETTLEMENT_HISTORY] gives: a station channel is a `Double`, and a 64-bit feature id loses its
 * low bits to one. A settlement index is a small integer and survives exactly.
 *
 * They are constant along the lane rather than varying per station, which is a little wasteful and is the
 * cheapest way to make "which two places does this connect" answerable from any point on it - including from
 * a station table sampled at an arbitrary arc length, which is the only access a consumer has.
 */
object SeaLaneChannels {

  /** Depth of water under this point on the lane, in metres below sea level. */
  const val DEPTH = "depth"

  /** Trade flow along the lane, on the same scale as a road's - see `simulateTraffic`. */
  const val TRAFFIC = "traffic"

  /** [SettlementChannels.INDEX] of the two ports, lower index first so the pair reads consistently. */
  const val FROM_SETTLEMENT = "from_settlement"
  const val TO_SETTLEMENT = "to_settlement"
}

object BridgeChannels {
  const val DECK_ELEVATION = "deck_elevation"

  /** Length of the deck along the road, in metres. */
  const val SPAN = "span"

  /** Half the carriageway width, in metres. */
  const val HALF_WIDTH = "half_width"

  /** Unit direction of the road at the crossing. */
  const val BEARING_X = "bearing_x"
  const val BEARING_Y = "bearing_y"
}
