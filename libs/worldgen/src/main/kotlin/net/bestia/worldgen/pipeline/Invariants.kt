package net.bestia.worldgen.pipeline

import net.bestia.worldgen.atonement.AtonementShrineChannels
import net.bestia.worldgen.bio.Biome
import net.bestia.worldgen.civ.BuildingChannels
import net.bestia.worldgen.civ.DistrictChannels
import net.bestia.worldgen.civ.GateChannels
import net.bestia.worldgen.civ.SettlementChannels
import net.bestia.worldgen.civ.SettlementTier
import net.bestia.worldgen.civ.Shoreline
import net.bestia.worldgen.civ.TownMetrics
import net.bestia.worldgen.civ.WallChannels
import net.bestia.worldgen.climate.SeasonalPrecipitation
import net.bestia.worldgen.core.Actor
import net.bestia.worldgen.core.ActorType
import net.bestia.worldgen.core.CellRegion
import net.bestia.worldgen.core.ChunkPos
import net.bestia.worldgen.core.FloatLayer
import net.bestia.worldgen.core.EventKind
import net.bestia.worldgen.core.FigureRole
import net.bestia.worldgen.core.IntLayer
import net.bestia.worldgen.core.LayerId
import net.bestia.worldgen.core.Faction
import net.bestia.worldgen.core.Parallel
import net.bestia.worldgen.core.SiteKind
import net.bestia.worldgen.core.WorldWrap
import net.bestia.worldgen.core.StageListener
import net.bestia.worldgen.core.WorldConfig
import net.bestia.worldgen.fields.D8
import net.bestia.worldgen.fields.SeaDistance
import net.bestia.worldgen.geo.ClosedBasins
import net.bestia.worldgen.history.SiteChannels
import net.bestia.worldgen.hydro.LakeChannels
import net.bestia.worldgen.karst.CaveChannels
import net.bestia.worldgen.place.PlaceRegions
import net.bestia.worldgen.poi.PoiChannels
import net.bestia.worldgen.poi.PoiKind
import net.bestia.worldgen.pop.BusinessCatalogue
import net.bestia.worldgen.pop.BusinessChannels
import net.bestia.worldgen.pop.EconomyChannels
import net.bestia.worldgen.resource.DepositChannels
import net.bestia.worldgen.resource.GoldEndowment
import net.bestia.worldgen.resource.MinableOre
import net.bestia.worldgen.resource.OreBody
import net.bestia.worldgen.resource.ResourceType
import net.bestia.worldgen.vector.Aabb
import net.bestia.worldgen.vector.AreaFeature
import net.bestia.worldgen.vector.FeatureEvaluator
import net.bestia.worldgen.vector.FeatureId
import net.bestia.worldgen.treasure.TreasureChannels
import net.bestia.worldgen.vector.FeatureKind
import net.bestia.worldgen.vector.FootprintFeature
import net.bestia.worldgen.coast.CoastChannels
import net.bestia.worldgen.vector.MarkerFeature
import net.bestia.worldgen.vector.PointFeature
import net.bestia.worldgen.vector.PointMarker
import net.bestia.worldgen.voxel.PropKind
import net.bestia.worldgen.vector.PolylineFeature
import net.bestia.worldgen.vector.Profiles
import net.bestia.worldgen.vector.Vec2d
import net.bestia.worldgen.vector.VectorFeature
import net.bestia.worldgen.voxel.ChunkMaterializer
import net.bestia.worldgen.voxel.PondWaterSampler
import net.bestia.worldgen.voxel.Stratigraphy
import java.util.Locale
import kotlin.math.max
import net.bestia.worldgen.civ.SettlementSpawnPoints
import net.bestia.worldgen.mana.CorruptionStage
import net.bestia.worldgen.spawn.SpawnerChannels
import net.bestia.worldgen.spawn.VegetationStandChannels
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.sqrt
import kotlin.math.min
import net.bestia.worldgen.voxel.SurfaceSampler

/**
 * The regression harness: properties every generated world must have, checked over as many seeds as you
 * care to wait for.
 *
 * Worldgen bugs are almost always *rare-seed* bugs. The pipeline is a hundred interacting parameters over
 * a space of 2^64 worlds, and the failure modes that matter - a river that flows uphill, a lake whose
 * surface is below its own bed, a settlement in the sea - appear in one seed in a few hundred and are
 * invisible in the one seed a developer happens to be looking at. Generating a thousand worlds and
 * asserting invariants is the only way to find them before players do.
 *
 * Each check is a property that is *cheap to state and expensive to violate*, which is the useful kind.
 * "Discharge never decreases downstream" is one line of physics and one loop, and if it ever fails then
 * the flow routing is broken in a way that quietly corrupts everything downstream of it.
 */
object Invariants {

  /** One violated property, with enough detail to reproduce it. */
  data class Violation(val seed: Long, val check: String, val detail: String) {
    override fun toString() = "seed $seed: $check - $detail"
  }

  /** What a sweep over many seeds found. */
  class Report(val seeds: Int, val violations: List<Violation>) {
    val isClean get() = violations.isEmpty()

    /** Violations grouped by which check failed, most frequent first. */
    fun byCheck(): List<Pair<String, Int>> = violations
      .groupingBy { it.check }
      .eachCount()
      .entries
      .sortedByDescending { it.value }
      .map { it.key to it.value }

    override fun toString() = if (isClean) {
      "Invariants: $seeds seeds clean"
    } else {
      "Invariants: ${violations.size} violations over $seeds seeds - " +
          byCheck().joinToString(", ") { "${it.first} x${it.second}" }
    }
  }

  /**
   * How much of the chunk tier the two checks that materialise props read.
   *
   * `checkVegetationStandsAdvertiseFillableCapacity` and `checkNoTreeStandsInAYard` are the only checks that
   * walk chunks one at a time, and they were measured at about 75 s on a 160-cell world and 105 s on a 600-cell
   * one - nearly all of what [check] costs, against a few seconds for the other sixty. A chunk's props need its
   * column heights, so there is no cheaper way to ask; what can be bounded is how many chunks are asked about.
   */
  enum class PropScan {
    /**
     * Every chunk the check's own geometry covers. What a seed sweep wants, because a sweep exists to find the
     * one world in a few hundred where a single tree stands in a yard.
     */
    EXHAUSTIVE,

    /**
     * A fixed handful of chunks, chosen evenly across that same geometry, so the cost no longer scales with how
     * big the stand or the town happens to be.
     *
     * A tripwire rather than a proof. It cannot say "no tree anywhere", only that none was found in the chunks
     * it looked at, and a world with no trees near its town passes it instead of failing the way the exhaustive
     * scan does - a sample that small cannot tell sparse from absent. Tests that only want to know the whole
     * battery still passes on some world use this; the exhaustive form stays covered by a test of its own.
     */
    SAMPLED
  }

  /**
   * Generates [seeds] worlds from [firstSeed] and checks all of them.
   *
   * ### One world per core, a batch at a time
   *
   * This was deliberately sequential, on the grounds that reading the seed of a failure straight off the
   * output matters more than throughput. It still does, and that is why [onSeed] is called from this
   * thread in seed order: the output is identical to what the sequential version printed.
   *
   * What changed is that worlds are *built* in batches of [Parallel.threads] first. Seeds are perfectly
   * independent - a different world, a different everything - so this is the one place in the module
   * where coarse-grained parallelism is available, and it scales far better than splitting the rows of a
   * single world does. A two-hundred-seed sweep is the slowest thing a developer here waits for.
   *
   * Batched rather than all at once because [onSeed] is handed the world itself, so every world in flight
   * has to stay in memory until its turn to be reported comes. A batch holds at most one world per core;
   * at the default 192 cells that is a few megabytes each, but a sweep at `--cells 512` should expect to
   * need a heap sized for a dozen of them.
   *
   * **That warning became binding when den density went up.** `SpawnerParams.candidateSpacing` dropped from
   * 2 500 m to 250 m, so a 128 km world samples a few hundred thousand Poisson candidates where it used to
   * sample thousands, and carries some tens of thousands of `BESTIA_SPAWN` markers instead of six hundred -
   * a few hundred megabytes per world at 512 cells, times one world per core in flight. A wide sweep at
   * `--cells 512` will spend its time in the collector or die in it. Sweep at 192-256 cells unless the
   * question genuinely needs a large world, and raise the heap when it does. `:worldgen:test` had to go to
   * 4 GB for the same reason.
   *
   * The candidate count still scales quadratically with the spacing, but the **marker** count no longer does:
   * `SpawnerStage` spends a per-cell creature budget, so lowering the spacing buys resolution rather than
   * dens. `SpawnerParams.starterPack` and its siblings are the lever on how many markers a world carries.
   *
   * Note that each build runs serially inside its own thread, since [Parallel.map] marks its workers as
   * being in a parallel region already. That is the right way round: twelve whole worlds at once keeps
   * every core busy for the entire sweep, where one world at a time leaves them idle through
   * priority-flood and the history simulation.
   */
  fun sweep(
    seeds: Int,
    firstSeed: Long = 1L,
    config: (Long) -> WorldConfig = { StandardWorld.demoConfig(it) },

    /**
     * The tuning every world in the sweep is built with.
     *
     * Here rather than defaulted inside the loop because judging a tuning change *is* what the sweep is for:
     * a candidate params file is accepted or rejected on what it does to the land-fraction and lake
     * distributions over a few hundred worlds. A sweep that quietly built the defaults while a file was on the
     * command line would report the wrong generator's figures, which is worse than not reading the file.
     */
    params: WorldParams = WorldParams.DEFAULT,

    /** Passed on to [check]. Exhaustive unless a caller is trading depth for time. */
    props: PropScan = PropScan.EXHAUSTIVE,

    /**
     * Called once per world, with the world itself so a caller can measure it.
     *
     * The world is passed because a sweep is the only place the seed-to-seed *spread* of anything is
     * visible, and a pass/fail is not a measurement: whether the land fraction sits at 0.50 on every seed
     * or wanders between 0.35 and 0.65 is what decides whether a tuning change is finished, and the
     * invariant's own loose bounds cannot tell you.
     */
    onSeed: (Long, Report, GeneratedWorld) -> Unit = { _, _, _ -> }
  ): Report {
    val violations = ArrayList<Violation>()
    val batch = Parallel.threads.coerceAtLeast(1)
    var done = 0

    while (done < seeds) {
      val size = minOf(batch, seeds - done)
      val offset = done

      // Checking inside the batch as well as building: the checks are several full passes over every
      // layer, and they read the world without touching it.
      val built = Parallel.map(size) { k ->
        val seed = firstSeed + offset + k
        val generated = StandardWorld.build(config(seed), StageListener.NONE, params)
        Triple(seed, Report(1, check(generated, props)), generated)
      }

      for ((seed, report, generated) in built) {
        violations.addAll(report.violations)
        onSeed(seed, report, generated)
      }

      done += size
    }

    return Report(seeds, violations)
  }

  /** Distance from a road or town inside which a den is "settled country". */
  private const val SETTLED_RANGE_METRES = 10_000.0

  /**
   * How close settled country's mean level may come to the whole world's before the ramp is not a ramp.
   *
   * Measured at 0.41 to 0.71 over twenty seeds, median 0.51, with the sparsest world in two hundred at 0.82.
   * See `checkSpawnersRespectCorruption` for why this is a ratio and what the absolute it replaced got wrong.
   */
  private const val SETTLED_MAX_LEVEL_RATIO = 0.85

  /** How far the corrupted share may sit from its target before it is a bug rather than a seed. */
  private const val CORRUPTED_SHARE_TOLERANCE = 0.03

  /** Most the near-town mean corruption may be, as a fraction of the mean over all land. */
  private const val CIVILISATION_SUPPRESSION_RATIO = 0.25

  /** How far upstream of a sea mouth its flare is measured against. See `checkRiversWidenToTheirMouths`. */
  private const val MOUTH_FLARE_REFERENCE = 2_000.0

  /** Metres above sea level a mouth's water may stand and still count as reaching the sea. */
  private const val MOUTH_SEA_TOLERANCE = 3.0

  /** Fewest sea mouths a world needs before the flare is judged at all. */
  private const val MIN_SEA_MOUTHS = 6

  /** Least the median sea mouth may open out by. The draw's floor is 1.3 before the pool-riffle term. */
  private const val MIN_MEDIAN_MOUTH_FLARE = 1.15

  /** Least ratio between the widest and the narrowest flare in one world, so mouths are not all alike. */
  private const val MIN_MOUTH_FLARE_SPREAD = 1.4

  /** Metres a hill may reach into a keep-out before the check calls it, for rounding in the placement. */
  private const val KNOLL_TOLERANCE = 5.0

  /** Every check against one world. [props] decides how many chunks the two prop-scanning checks read. */
  fun check(generated: GeneratedWorld, props: PropScan = PropScan.EXHAUSTIVE): List<Violation> {
    val out = ArrayList<Violation>()
    val seed = generated.config.seed

    fun fail(check: String, detail: String) = out.add(Violation(seed, check, detail))

    checkLayersAreFinite(generated, ::fail)
    checkLandFraction(generated, ::fail)
    checkDischargeGrowsDownstream(generated, ::fail)
    checkWaterIsWhereTheBiomeSaysItIs(generated, ::fail)
    checkTheWorldHasStandingWater(generated, ::fail)
    checkLakesStandAboveTheirBeds(generated, ::fail)
    checkClosedBasinsCanHoldWater(generated, ::fail)
    checkNormalisedLayersAreInRange(generated, ::fail)
    checkSeasonalPrecipitationSumsToTheAnnualField(generated, ::fail)
    checkRiverBedsDescend(generated, ::fail)
    checkRiverBanksHoldTheirWater(generated, ::fail)
    checkRiversWidenToTheirMouths(generated, ::fail)
    checkKnollsStandClearOfWhatIsBuilt(generated, ::fail)
    checkFeatureBoundsContainTheirGeometry(generated, ::fail)
    checkNoSettlementInTheSea(generated, ::fail)
    checkSettlementsAreSeparated(generated, ::fail)
    checkDepositsAreWellFormed(generated, ::fail)
    checkOreDepositsAreSpacedApart(generated, ::fail)
    checkEveryOreIsInTheWorld(generated, ::fail)
    checkGoldHoldsItsEndowment(generated, ::fail)
    checkFjordSillsAreShallowerThanTheirBasins(generated, ::fail)
    // Was written and never registered, so the property the architecture document lists as asserted was not
    // being checked by anything. Registered here rather than left as documentation of an intention.
    checkOceanBorderIsOcean(generated, ::fail)

    // Steps 8 to 10.
    checkHistoryIsSelfConsistent(generated, ::fail)
    checkTheWorldHasHadTwoPeoples(generated, ::fail)
    checkEveryBattleHasItsField(generated, ::fail)
    checkFamiliesHoldTogether(generated, ::fail)
    checkGodsAndCultsHoldTogether(generated, ::fail)
    checkWorldBossesHoldTogether(generated, ::fail)
    checkEventsRespectSettlementLifetimes(generated, ::fail)
    checkNoEventCitesAPrunedCause(generated, ::fail)
    checkArtifactChainsAreOrdered(generated, ::fail)
    checkArtifactsHaveOneKeeper(generated, ::fail)
    checkEveryRestingArtifactCanBeDugUp(generated, ::fail)
    checkEveryRuinHasAnEvent(generated, ::fail)
    checkStructuralMarkersFitTheQueryMargin(generated, ::fail)
    checkBuildingsBelongToTheirSettlement(generated, ::fail)
    checkNothingIsBuiltInWater(generated, ::fail)
    checkWalledSettlementsHaveAGate(generated, ::fail)
    checkEveryStandingSettlementCanEat(generated, ::fail)
    checkEmploymentAddsUp(generated, ::fail)
    checkBusinessesAreWellFormed(generated, ::fail)
    checkRoadsideInnsAreOnTheRoad(generated, ::fail)
    checkRoadsLieOnTheGround(generated, ::fail)
    checkSeaLanesStayAtSea(generated, ::fail)
    checkBuiltSitesAreWhereTheyClaim(generated, ::fail)
    checkCavesAreWellFormed(generated, ::fail)
    checkCanopyCoverAgreesWithTheBiome(generated, ::fail)
    checkPondsHoldWaterWithoutAWall(generated, ::fail)
    checkVolcanicBiomesStandOnVolcanoes(generated, ::fail)

    // Mana and corruption.
    checkCorruptionHitsItsTarget(generated, ::fail)
    checkCorruptionAvoidsCivilisation(generated, ::fail)
    checkWoundsAreInCorruptedGround(generated, ::fail)

    // Bestia spawners.
    checkTheWorldHasACoastline(generated, ::fail)
    checkCoastlineLengthIsPlausible(generated, ::fail)
    checkCoastlineIsAtTheWaterline(generated, ::fail)
    checkNoCoastlineAroundALake(generated, ::fail)

    checkTheWorldHasSpawners(generated, ::fail)
    checkSpawnersAreOnDryLand(generated, ::fail)
    checkSpawnersAreWellFormed(generated, ::fail)
    checkSpawnersNearHomeAreGentle(generated, ::fail)
    checkSpawnersRespectCorruption(generated, ::fail)

    // Vegetation props and the stands that look after them.
    checkTheWorldHasVegetationStands(generated, ::fail)
    checkVegetationStandsAreOnDryLand(generated, ::fail)
    checkVegetationStandsAreWellFormed(generated, ::fail)
    checkVegetationStandsAreWooded(generated, ::fail)
    checkVegetationStandsAdvertiseFillableCapacity(generated, props, ::fail)
    checkPropsAreWellPlaced(generated, ::fail)
    checkNoTreeStandsInAYard(generated, props, ::fail)
    checkPoisStand(generated, ::fail)
    checkDistrictsHoldTheirBuildings(generated, ::fail)
    checkBuiltTownsHaveStreets(generated, ::fail)

    // Place names. Not a stage, so nothing above has touched it - see `place/PlaceRegions`.
    checkEveryCornerOfTheWorldIsNamed(generated, ::fail)

    return out
  }

  /**
   * A vector pond is water the terrain can actually hold.
   *
   * Three claims, and the third is the one this was written for.
   *
   * - **A pond is level and above its own bed.** Cheap, and it catches a producer that has written the two
   *   channels the wrong way round.
   * - **A pond stands on land.** `PondStage` gates on this at the centroid; here it is re-checked so that
   *   the gate failing open would be visible rather than silent.
   * - **A pond has no wall of water at its shore.** This is the failure areal water invites and no other
   *   tier has: the pond's extent is the *ring*, so a column just outside it gets no water however low the
   *   ground there is. If the ring is drawn inside the waterline, the result is a step of standing water
   *   with dry ground beside it - measured at up to thirty metres on the first attempt, which sized the ring
   *   from the trough's floor rather than from where its wall crosses the water surface. Sampling just
   *   outside the ring and requiring the ground there to be at or near the surface is what says the ring is
   *   in the right place, and it is a claim about the *finished* terrain rather than about the trough
   *   profile the producer solved against - so detail noise and every other feature are included.
   */
  /**
   * A district contains the buildings it was grown from.
   *
   * The one claim worth checking, and it is not trivially true: the ring is a convex hull of building corners
   * pushed outward, then *simplified* to fit `Ring.MAX_VERTICES`, and simplification cuts corners off. A
   * district of two hundred buildings loses well over a hundred vertices, and each one it loses moves the
   * boundary inward across ground that had a building on it. If that ever bites, this is where it shows.
   *
   * Stated as "at least as many as it claims", against the count the producer stored, because the hull may
   * legitimately contain buildings of *other* quarters that interleave with this one.
   */
  private fun checkDistrictsHoldTheirBuildings(
    generated: GeneratedWorld,
    fail: (String, String) -> Unit
  ) {
    val districts = generated.world.features.all()
      .filter { it.kind == FeatureKind.DISTRICT }
      .filterIsInstance<AreaFeature>()
    if (districts.isEmpty()) return

    var checked = 0
    for (district in districts) {
      val claimed = district.attribute(DistrictChannels.BUILDINGS).toInt()
      val inside = generated.world.features.query(district.bbox)
        .count { it.kind == FeatureKind.BUILDING && district.contains(it.bbox.centerX, it.bbox.centerY) }

      if (inside < claimed) {
        fail(
          "districts hold their buildings",
          "$district was grown from $claimed buildings and its ring contains $inside"
        )
        return
      }
      checked++
    }
    require(checked == districts.size)
  }

  /**
   * A town with buildings has streets.
   *
   * Habit 6, aimed at the one way the layout can fail without failing anything else: every plot in `TownStage`
   * is cut from a street, so a town whose streets vanished should have no buildings either - unless the
   * buildings came from somewhere the street network no longer backs, which is a layout that has quietly
   * stopped being a layout. Nothing else here would notice: the buildings are in their settlement, inside
   * their districts, out of the water, and standing on ground.
   *
   * Length rather than count, and a floor rather than zero, because a single stub is the same failure as none.
   */
  private fun checkBuiltTownsHaveStreets(generated: GeneratedWorld, fail: (String, String) -> Unit) {
    for (town in TownMetrics.of(generated)) {
      if (town.buildings < MIN_BUILDINGS_FOR_STREETS) continue
      if (town.streetMetres >= MIN_STREET_METRES) continue

      fail(
        "built towns have streets",
        "settlement ${town.settlement}, a ${town.tier}, has ${town.buildings} buildings and " +
            "${town.streetMetres.toInt()} m of street"
      )
      return
    }
  }

  /**
   * A river's water is held by its own banks.
   *
   * **The check that did not exist while the defect it describes was shipping.** `checkRiverBedsDescend`
   * above is the only other thing asserted about a river bed, and it says of itself that it cannot fail -
   * so nothing in this harness had an opinion about whether the water a channel carries is contained by
   * the ground beside it. It was not: the bed came from the depression-filled **kilometre** raster while
   * the chunk tier lifts that raster plus up to 15-24 m of analytic detail, against a channel two metres
   * deep. Wherever the detail put the real ground below the coarse bed, the river materialised as a slab
   * of water standing above its own banks, with sheer sides where the sampler's half-width cutoff clipped
   * it. Every test was green.
   *
   * The direct analogue of [checkPondsHoldWaterWithoutAWall], and deliberately built from the same parts
   * rather than from a parallel set: probe outside the water, read the **finished** heightfield - base
   * surface plus every vector feature in `(priority, id)` order, which is what a player stands on and what
   * the producer, solving against its own profile alone, cannot see - and skip the earthworks that arrive
   * afterwards.
   *
   * The tolerance is much tighter than the ponds' [MAX_SHORE_WALL], and that is the point rather than an
   * oversight. A pond's ring is a two-dozen-vertex polygon solved against a profile, so a metre or two of
   * mismatch is expected. A river's containment is now a *construction*: the bed is the corridor's own
   * lowest ground minus a freeboard, so the bank can only fail to hold the water if something is actually
   * wrong. [MAX_RIVER_BANK_WALL] leaves room for station-spline error between probes and nothing else.
   */
  /**
   * Whether a feature actually covers a point, rather than merely having a bounding box around it.
   *
   * **A bounding box is useless for a long linear feature**, and using one here silently retired the whole
   * bank check: a road crossing the world has a world-sized box, so every probe on every river read as
   * "standing in an earthwork" and was skipped. Four rivers, a hundred and ninety-two probes, not one of
   * them measured - and the check went green while doing nothing, which is the failure mode this module
   * keeps shipping. It was the habit-6 counter beside it that caught this, not a test.
   *
   * A polyline is asked for its corridor, which is the width it actually reshapes; an area for its ring; a
   * point for its radius. The bbox is kept only as the fallback for a kind with no better answer, where it
   * is at least conservative in the safe direction.
   */
  private fun covers(feature: VectorFeature, at: Vec2d): Boolean {
    if (!feature.bbox.contains(at.x, at.y)) return false

    return when (feature) {
      is PolylineFeature -> {
        val corridor = runCatching {
          feature.stations.channel(Profiles.CHANNEL_CORRIDOR)
        }.getOrNull() ?: return true

        val hit = feature.centerline.project(at)
        hit.distance <= feature.stations.sample(corridor, hit.u)
      }

      // The bbox, deliberately, and not `ring.contains`. An area's profile eases outside its own ring -
      // an oxbow drops its bank over a shoulder the ring does not describe - so the ring is too strict for
      // the question being asked, which is "did this reshape the ground here" rather than "is this point
      // inside it". `AreaFeature.MAX_AREA_EXTENT` caps these at 8 km and most are far smaller, so the box
      // is close to the shape; it is only for a long linear feature that a box is useless.
      is AreaFeature -> true
      is PointFeature -> at.distanceTo(feature.center) <= feature.radius
      else -> true
    }
  }

  private fun checkRiverBanksHoldTheirWater(
    generated: GeneratedWorld,
    fail: (String, String) -> Unit
  ) {
    val seaLevel = generated.config.seaLevel
    val standing = generated.world.layers[LayerId.WATER_LEVEL] as? FloatLayer
    var rivers = 0
    var probes = 0
    var skipRaised = 0
    var skipInside = 0
    var skipLake = 0
    var skipLater = 0
    var skipJunction = 0
    var skipChannel = 0
    var skipSea = 0
    var worst = 0.0
    var worstAt = Vec2d.ZERO
    var worstRiver = ""
    var worstDetail = ""

    for (feature in generated.world.features.all()) {
      if (feature.kind != FeatureKind.RIVER_CHANNEL) continue
      val river = feature as? PolylineFeature ?: continue

      val water = runCatching { river.stations.channel(Profiles.CHANNEL_WATER_ELEVATION) }.getOrNull()
        ?: continue
      rivers++
      val width = river.stations.channel(Profiles.CHANNEL_WIDTH)

      // One evaluator per river, built the way `ChunkHeightSampler` builds one per chunk.
      val neighbours = generated.world.features.query(river.bbox.expanded(SHORE_PROBE * 2))
      val evaluator = FeatureEvaluator(neighbours)
      val later = neighbours.filter { it.kind in RECUTS_A_RIVER_BANK || it.kind in AFTER_HYDROLOGY }

      // Other channels and the discs that smooth their junctions. Ground inside one of those is another
      // river's **bed**, not this one's bank, and it is below a water line for the same reason this one's
      // bed is. A confluence is precisely where that happens: three channels overlap, the trunk cuts
      // deepest, and the probe two metres off a tributary's edge lands in the trunk. Measuring it as a wall
      // asks the tributary to stand above the river it flows into.
      val otherChannels = neighbours
        .filterIsInstance<PolylineFeature>()
        .filter { it.kind == FeatureKind.RIVER_CHANNEL && it.id != river.id }
      val junctions = neighbours.filterIsInstance<PointFeature>()
        .filter { it.kind == FeatureKind.RIVER_CONFLUENCE }

      // Features that *raise* ground rather than cut it. A moraine is a ridge piled on with `ADD`, and a
      // narrow one - eight metres of half-width carrying five of height - sits under a channel without
      // reaching the ground either side of it. The corridor probe then finds only the crest and grades the
      // bed to it, so the water stands metres above land a stone's throw away and the reach reads as
      // perched. That is real and worth fixing, but it is a gap in how the channel and the ridge are
      // reconciled rather than a bank that fails to hold water, and holding this check to it only buries
      // the thing it does measure. Skipped by *station*, not by probe: the ridge is under the river, not
      // beside it.
      val raisers = neighbours.filter { it.kind in RAISES_THE_GROUND }

      // Every fifth station: the bed is a running minimum over a smooth field, so neighbouring stations
      // carry almost the same answer and probing all of them buys nothing for five times the cost.
      for (station in 0 until river.stations.stationCount step BANK_PROBE_STRIDE) {
        val s = river.centerline.arcLengthAt(station)
        val surface = river.stations.valueAt(water, station)
        val halfWidth = river.stations.valueAt(width, station) * 0.5
        if (halfWidth <= 0.0) continue

        val at = river.centerline.pointAt(s)
        if (raisers.any { covers(it, at) }) { skipRaised++; continue }

        val normal = river.centerline.tangentAt(s).perpendicular()

        // Clear of the profile's own bank wobble, which moves the real bank in and out by
        // `HydrologyParams.bankRoughness` of the width - over two metres on the widest channels. A fixed
        // two-metre probe lands *inside* the channel wherever the wobble pushes the bank outwards, reads
        // the carved bed as if it were the bank, and reports a metre or two of wall that is not there.
        // The same share `RiverWaterSampler` reaches by, for the same reason and in the same direction.
        val reach = max(RIVER_BANK_PROBE, halfWidth * 2.0 * BANK_WOBBLE_SHARE)

        for (side in intArrayOf(-1, 1)) {
          val outside = at + normal * (side * (halfWidth + reach))

          // A river running into a lake legitimately has water beside it rather than bank.
          val lake = standing?.sampleBilinear(outside.x, outside.y) ?: Float.NaN.toDouble()
          if (!lake.isNaN() && lake >= surface) { skipLake++; continue }
          // Back inside this river's own channel. Stepping along the normal is only "outside" while the
          // line is locally straight: on a tight bend the point lands on the inside of the curve, where the
          // nearest part of the centreline is nearer than the half-width. That is bed, and measuring it as
          // bank reports the channel's own floor as a wall beside it.
          val own = river.centerline.project(outside)
          val ownHalf = river.stations.sample(width, own.u) * 0.5
          if (own.distance <= ownHalf) { skipInside++; continue }

          if (later.any { covers(it, outside) }) { skipLater++; continue }
          // The probe offset is allowed on this one too, exactly as it is on the channels below. A
          // junction disc smooths the ground out to its radius, so a point a couple of metres past the rim
          // is still junction rather than bank - and without the symmetry the check reports a metre of
          // shortfall in the one ring of ground where two beds at different depths are being blended.
          if (junctions.any { outside.distanceTo(it.center) <= it.radius + RIVER_BANK_PROBE }) {
            skipJunction++
            continue
          }
          if (otherChannels.any { other ->
              if (!other.bbox.contains(outside.x, outside.y)) {
                false
              } else {
                // The whole corridor, not just the wetted width: a channel's shoulder is ground it
                // grades down to its own bed, so a point inside one is that river's floodplain rather
                // than this river's bank. At a junction the two rivers' corridors overlap and the deeper
                // of the two wins the ground - which is what a confluence is, and not a wall.
                val hit = other.centerline.project(outside)
                val corridor =
                  other.stations.sample(other.stations.channel(Profiles.CHANNEL_CORRIDOR), hit.u)
                hit.distance <= corridor
              }
            }
          ) { skipChannel++; continue }

          val ground = evaluator.heightAt(
            outside.x, outside.y, generated.base.heightAt(outside.x, outside.y)
          )
          if (ground <= seaLevel) { skipSea++; continue }

          probes++
          val below = surface - ground
          if (below > worst) {
            worst = below
            worstAt = outside
            worstRiver = river.toString()
            val bare2 = generated.base.heightAt(outside.x, outside.y)
            val profile = (-6..6).joinToString(" ") { step ->
              val p = at + normal * (step * (halfWidth + reach) / 6.0)
              "%.0f".format(Locale.ROOT, generated.base.heightAt(p.x, p.y))
            }
            val bedHere = river.stations.valueAt(
              river.stations.channel(Profiles.CHANNEL_BED_ELEVATION), station
            )
            worstDetail = "bed=${"%.1f".format(Locale.ROOT, bedHere)} lateral[$profile] " + "water=${"%.1f".format(Locale.ROOT, surface)} " +
                "ground=${"%.1f".format(Locale.ROOT, ground)} " +
                "bare=${"%.1f".format(Locale.ROOT, bare2)} " +
                "halfWidth=${"%.1f".format(Locale.ROOT, halfWidth)} " +
                "reach=${"%.1f".format(Locale.ROOT, reach)} " +
                "ownDist=${"%.1f".format(Locale.ROOT, own.distance)}"
          }
        }
      }
    }

    // Habit 6, in the shape this check can actually promise. A world with no rivers has no bank to hold
    // anything and is not evidence of a bug - a small test world is routinely one. A world *with* rivers and
    // no probe is: it means every probe was skipped, and the skips are broad enough (other channels, their
    // corridors, junction discs, later earthworks) that getting them wrong would silently retire the check
    // rather than break it.
    if (rivers > 0 && probes == 0) {
      fail(
        "river banks are probed",
        "$rivers river channels and not one bank probe survived the skips " +
            "(raised=$skipRaised inside=$skipInside lake=$skipLake later=$skipLater " +
            "junction=$skipJunction " +
            "channel=$skipChannel sea=$skipSea)"
      )
      return
    }

    if (worst > MAX_RIVER_BANK_WALL) {
      // What is standing over the worst point, and what the ground would have been without it. This check
      // has three quite different causes - a bed measured against the wrong surface, a feature that carved
      // afterwards, and a junction where the probe lands in another channel - and the shortfall alone does
      // not tell them apart. Computed only on failure.
      val covering = generated.world.features
        .query(Aabb(worstAt.x - 1.0, worstAt.y - 1.0, worstAt.x + 1.0, worstAt.y + 1.0))
        .groupingBy { it.kind.name }
        .eachCount()
      val bare = generated.base.heightAt(worstAt.x, worstAt.y)
      fail(
        "river bank is not a wall",
        "$worstRiver carries water ${"%.1f".format(Locale.ROOT, worst)} m above the ground beside it " +
            "at (${worstAt.x.toInt()}, ${worstAt.y.toInt()}) [$worstDetail covering=$covering]"
      )
    }
  }

  private fun checkPondsHoldWaterWithoutAWall(
    generated: GeneratedWorld,
    fail: (String, String) -> Unit
  ) {
    val ponds = generated.world.features.all()
      .filter { it.kind in PondWaterSampler.KINDS }
      .filterIsInstance<AreaFeature>()
    if (ponds.isEmpty()) return

    val seaLevel = generated.config.seaLevel

    for (pond in ponds) {
      val surface = runCatching { pond.attribute(LakeChannels.SURFACE_ELEVATION) }.getOrNull()
      if (surface == null) {
        fail("pond channels", "$pond carries no ${LakeChannels.SURFACE_ELEVATION}")
        continue
      }
      val floor = pond.attribute(LakeChannels.FLOOR_ELEVATION)
      if (floor >= surface) {
        fail("pond stands above its bed", "$pond has a bed at $floor under a surface at $surface")
      }
      if (surface <= seaLevel) {
        fail("pond is on land", "$pond stands at $surface, at or below sea level $seaLevel")
      }

      // Just outside the ring, along the outward normal at every vertex. The ground there is the *finished*
      // heightfield - base surface plus every vector feature in (priority, id) order - which is what a
      // player stands on and is what the producer, solving against the trough profile alone, cannot see.
      //
      // One evaluator per pond, built the same way `ChunkHeightSampler` builds one per chunk. Going through
      // `generated.columns` instead would mean materialising a thousand columns to read two dozen.
      val neighbours = generated.world.features.query(pond.bbox.expanded(SHORE_PROBE * 2))
      val evaluator = FeatureEvaluator(neighbours)

      // Earthworks that arrive *after* the pond does. `PondStage` runs before settlement and town, so a
      // road cut or a graded building platform beside a lake is ground the producer could not have seen
      // when it chose the water level - and lowering ground next to standing water is what those features
      // are for. Two ponds in six hundred on a 200-seed sweep at 256 cells, and it is the civil engineering
      // that is questionable there, not the lake. Skipping the probe rather than widening the tolerance
      // keeps the claim exact everywhere else.
      val earthworks = neighbours.filter { it.kind in RESHAPES_THE_GROUND }

      var worst = 0.0
      var worstAt = Vec2d.ZERO
      for (i in 0 until pond.ring.vertexCount) {
        val vertex = pond.ring.vertex(i)

        // The *local* outward normal, averaged over the two edges meeting at this vertex, not a radial from
        // the centroid. On a long thin pond a radial direction near the caps points along the shore rather
        // than across it, so the probe walks twenty metres down the lake and reports the water it finds
        // there as a wall. The ring is counter-clockwise, so an edge's outward normal is its tangent turned
        // the other way.
        val before = outwardOf(pond.ring.vertex(i - 1), vertex)
        val after = outwardOf(vertex, pond.ring.vertex(i + 1))
        val outward = (before + after).normalized()
        if (outward.lengthSquared == 0.0) continue
        val outside = vertex + outward * SHORE_PROBE
        if (pond.ring.contains(outside)) continue
        if (earthworks.any { it.bbox.contains(outside.x, outside.y) }) continue

        val ground = evaluator.heightAt(outside.x, outside.y, generated.base.heightAt(outside.x, outside.y))
        val below = surface - ground
        if (below > worst) {
          worst = below
          worstAt = outside
        }
      }

      if (worst > MAX_SHORE_WALL) {
        fail(
          "pond shore is not a wall",
          "$pond stands at $surface with ground ${"%.1f".format(Locale.ROOT, worst)} m below it " +
              "just outside its ring at (${worstAt.x.toInt()}, ${worstAt.y.toInt()})"
        )
      }
    }
  }

  /**
   * The canopy raster says what the biome map says, and says *something*.
   *
   * Three claims, separately named so a failure points at one of them.
   *
   * - **No canopy over open ocean.** Tested only on cells whose eight neighbours are also sea, because the
   *   classifier's boundary warp displaces a lookup by up to 420 m and can legitimately reach one cell inland
   *   from a coastal water cell. An interior ocean cell has no such excuse, and cover there would mean the
   *   biome term is not being consulted at all.
   * - **Forests are wooded.** The one claim that would fail if the stage ran and produced nothing, which is
   *   the failure mode this module has shipped three times: a subsystem that is complete, tested, and never
   *   reached looks exactly like one that works. A bound rather than a value, because the density is tuned by
   *   measurement and re-tuning it must not break this.
   * - **Grassland is not a forest.** The check that catches the specific mistake this stage was written
   *   around: `Biome.litter` puts grassland at four fifths of a temperate forest, and using it as the
   *   vegetation term - which is what the plan for this phase said to do - plants a wood on every prairie.
   *   Comparative as well as absolute, so a world-wide density change moves both sides together.
   */
  private fun checkCanopyCoverAgreesWithTheBiome(
    generated: GeneratedWorld,
    fail: (String, String) -> Unit
  ) {
    val cover = generated.world.layers[LayerId.CANOPY_COVER] as? FloatLayer ?: return
    val biome = generated.world.layers[LayerId.BIOME] as? IntLayer ?: return
    val region = cover.region

    var forestSum = 0.0
    var forestCells = 0
    var openSum = 0.0
    var openCells = 0

    fun biomeAt(x: Int, y: Int) =
      Biome.entries.getOrNull(biome[region.minX + x, region.minY + y])

    for (y in 0 until region.height) {
      for (x in 0 until region.width) {
        val here = biomeAt(x, y) ?: continue
        val value = cover[region.minX + x, region.minY + y].toDouble()

        when (here) {
          Biome.OCEAN -> {
            if (value > 0.0 && surroundedBySea(::biomeAt, region, x, y)) {
              fail(
                "canopy cover agrees with the biome",
                "cover $value on an ocean cell at ($x,$y) with nothing but sea around it"
              )
              return
            }
          }

          Biome.TEMPERATE_FOREST, Biome.TEMPERATE_RAINFOREST, Biome.TAIGA,
          Biome.TROPICAL_RAINFOREST, Biome.TROPICAL_SEASONAL_FOREST -> {
            forestSum += value
            forestCells++
          }

          Biome.GRASSLAND, Biome.DRYLAND -> {
            openSum += value
            openCells++
          }

          else -> Unit
        }
      }
    }

    if (forestCells >= MIN_CELLS_TO_JUDGE) {
      val mean = forestSum / forestCells
      if (mean < MIN_FOREST_COVER) {
        fail(
          "canopy cover agrees with the biome",
          "forest biomes average $mean canopy over $forestCells cells, under $MIN_FOREST_COVER"
        )
        return
      }

      if (openCells >= MIN_CELLS_TO_JUDGE) {
        val open = openSum / openCells
        if (open >= mean * MAX_OPEN_SHARE_OF_FOREST) {
          fail(
            "canopy cover agrees with the biome",
            "grassland and steppe average $open canopy against forest's $mean, which is not a distinction"
          )
        }
      }
    }
  }

  /** Whether every one of a cell's eight neighbours is also ocean. Edge cells count as surrounded. */
  private fun surroundedBySea(
    biomeAt: (Int, Int) -> Biome?,
    region: CellRegion,
    x: Int,
    y: Int
  ): Boolean {
    for (dy in -1..1) {
      for (dx in -1..1) {
        val nx = x + dx
        val ny = y + dy
        if (nx < 0 || ny < 0 || nx >= region.width || ny >= region.height) continue
        if (biomeAt(nx, ny) != Biome.OCEAN) return false
      }
    }
    return true
  }

  /**
   * The four built sites stand on dry land, name what they are built on, and keep their distance.
   *
   * Four separate claims, and each one is a different way for the placement scan to be wrong:
   *
   * - **Nothing is founded in water.** The scans all test elevation against sea level, so this catches the test
   *   being dropped or applied to the wrong layer - and a keep in the sea is the most visible possible failure.
   * - **A mine names a real deposit.** Mines are placed *at* an `ORE_DEPOSIT` marker, so the join is positional
   *   and checkable. A mine with no deposit under it is a hole in the ground, and it is exactly what would
   *   happen if the candidate position drifted from the marker it came from.
   * - **A lighthouse is coastal.** Its whole purpose is guarding an approach, and the check is against
   *   the finished sea.
   * - **A lighthouse and a monastery are clear of any settlement.** Both are defined by *not* being in a town:
   *   a light inside a town is a lamp, and a monastery on the best farmland is a manor.
   *
   * Not a check that these sites exist. Whether a civilisation ever builds one depends on a thousand years of
   * technology and war, so a world can legitimately have none - and `history/SpecialSitesTest` pins existence to
   * a seed that does, rather than making this vacuous on the ones that do not.
   */
  private fun checkBuiltSitesAreWhereTheyClaim(generated: GeneratedWorld, fail: (String, String) -> Unit) {
    val elevation = generated.world.layers[LayerId.ELEVATION] as? FloatLayer ?: return
    val waterLevel = generated.world.layers[LayerId.WATER_LEVEL] as? FloatLayer ?: return
    val lakeId = generated.world.layers[LayerId.LAKE_ID] as? IntLayer ?: return
    val toSea = SeaDistance.of(waterLevel, lakeId)
    val seaLevel = generated.config.seaLevel

    val built = setOf(
      FeatureKind.MINE, FeatureKind.MONASTERY, FeatureKind.FORT, FeatureKind.LIGHTHOUSE, FeatureKind.SHRINE
    )

    val all = generated.world.features.all()
    val deposits = all.filter { it.kind == FeatureKind.ORE_DEPOSIT }.filterIsInstance<PointMarker>()
    val settlements = all.filter { it.kind == FeatureKind.SETTLEMENT }.filterIsInstance<PointMarker>()

    for (feature in all) {
      if (feature.kind !in built) continue
      val marker = feature as? PointMarker ?: continue
      val at = marker.position

      if (elevation.sampleBilinear(at.x, at.y) <= seaLevel) {
        fail("built sites are where they claim", "${feature.kind} ${feature.id} stands in water")
        return
      }

      when (feature.kind) {
        FeatureKind.MINE -> {
          val named = deposits.any { it.position.distanceTo(at) <= MINE_DEPOSIT_TOLERANCE }
          if (!named) {
            fail(
              "built sites are where they claim",
              "mine ${feature.id} has no ore deposit within ${MINE_DEPOSIT_TOLERANCE.toInt()} m of it"
            )
            return
          }
        }

        FeatureKind.LIGHTHOUSE -> {
          if (toSea.sampleBilinear(at.x, at.y) > LIGHTHOUSE_COAST_TOLERANCE) {
            fail("built sites are where they claim", "lighthouse ${feature.id} is not on the coast")
            return
          }
          if (settlements.any { it.position.distanceTo(at) < BUILT_SITE_CLEARANCE }) {
            fail("built sites are where they claim", "lighthouse ${feature.id} stands inside a settlement")
            return
          }
        }

        FeatureKind.MONASTERY -> {
          if (settlements.any { it.position.distanceTo(at) < BUILT_SITE_CLEARANCE }) {
            fail("built sites are where they claim", "monastery ${feature.id} stands inside a settlement")
            return
          }
        }

        /*
         * A shrine is clear of any settlement, and it **names an Order**.
         *
         * The second half is the one worth asserting on every seed. A shrine's Order is a station channel rather
         * than a `FeatureKind`, which is the trade `SiteKind.SHRINE` documents taking - and the cost of that
         * trade is exactly this: nothing in the type system stops an unset channel reaching the materialiser,
         * where `TownStructures.shrineColumn` would quietly build a Chaos cairn for it. A `-1` here means a
         * player is looking at the wrong Order's monument, which is a lore bug no map or section view would show.
         */
        FeatureKind.SHRINE -> {
          if (settlements.any { it.position.distanceTo(at) < BUILT_SITE_CLEARANCE }) {
            fail("built sites are where they claim", "shrine ${feature.id} stands inside a settlement")
            return
          }
          val order = runCatching { marker.attribute(SiteChannels.Faction).toInt() }.getOrNull()
          if (order == null || order !in Faction.entries.indices) {
            fail(
              "built sites are where they claim",
              "shrine ${feature.id} names no Order (${SiteChannels.Faction} = $order), so it would " +
                  "materialise as whichever structure the fallback happens to be"
            )
            return
          }
        }

        else -> Unit
      }
    }
  }

  /**
   * Every sea lane is over open water for its whole length, and none of it is in the ocean margin.
   *
   * Both halves matter and the second is the subtle one. The margin is the band of forced deep water that hides
   * the east-west wrap, so a lane routed through it is a road across the seam by another name - a player
   * following that lane sails off one edge of the world and arrives at the other. The water cost field forbids
   * those cells outright, so this holds by construction; asserting it is what would catch the field being built
   * from the wrong predicate, which is a change nothing else in the pipeline would notice.
   *
   * Deliberately **not** a check that lanes exist. Most worlds have none, correctly: a lane needs two cities
   * that a road cannot join, and a world whose cities all sit on one landmass has no such pair. Measured, 3 to 6
   * worlds in 15 have at least one, rising with world size. The existence claim is therefore pinned to a seed
   * that does have them, in `civ/SeaLaneTest` - because an unconditional version here would fail on most seeds,
   * and a conditional one would be the vacuous kind this module has been bitten by.
   */
  private fun checkSeaLanesStayAtSea(generated: GeneratedWorld, fail: (String, String) -> Unit) {
    val lanes = generated.world.features.all().filter { it.kind == FeatureKind.SEA_LANE }
    if (lanes.isEmpty()) return

    val waterLevel = generated.world.layers[LayerId.WATER_LEVEL] as? FloatLayer ?: return
    val lakeId = generated.world.layers[LayerId.LAKE_ID] as? IntLayer ?: return
    val metres = waterLevel.region.resolution.metresPerCell
    val wrap = WorldWrap(generated.config)

    for (lane in lanes) {
      val marker = lane as? MarkerFeature ?: continue

      for (point in marker.centerline.points) {
        val x = (point.x / metres).toInt()
        val y = (point.y / metres).toInt()

        if (waterLevel[x, y].isNaN() || lakeId[x, y] != 0) {
          fail(
            "sea lanes stay at sea",
            "${lane.id} leaves open water at (${point.x.toInt()},${point.y.toInt()})"
          )
          return
        }

        if (wrap.isInOceanBorder(point.x, point.y)) {
          fail(
            "sea lanes stay at sea",
            "${lane.id} enters the ocean margin at (${point.x.toInt()},${point.y.toInt()})"
          )
          return
        }
      }
    }
  }

  // --- Step 10: history ------------------------------------------------------------------------------

  /**
   * Founding and abandonment years make sense, and a settlement's population matches its state.
   *
   * The cheapest possible check on the simulation, and the one that catches an off-by-one in the year loop or
   * a settlement that was abandoned and then went on growing - both of which are invisible downstream except
   * as a ruin with two hundred people living in it.
   */
  private fun checkHistoryIsSelfConsistent(
    generated: GeneratedWorld,
    fail: (String, String) -> Unit
  ) {
    val chronicle = generated.world.chronicle
    if (chronicle.events.isEmpty()) return

    for (record in chronicle.settlements) {
      if (record.wasFounded && record.foundedYear !in chronicle.span) {
        fail("history is self consistent", "settlement ${record.index} founded in ${record.foundedYear}")
        return
      }
      if (record.isRuin) {
        if (record.abandonedYear < record.foundedYear) {
          fail(
            "history is self consistent",
            "settlement ${record.index} was abandoned in ${record.abandonedYear}, before it was founded"
          )
          return
        }
        if (record.population != 0) {
          fail("history is self consistent", "ruin ${record.index} has ${record.population} people in it")
          return
        }
      } else if (record.wasFounded && record.population <= 0) {
        fail("history is self consistent", "standing settlement ${record.index} has nobody in it")
        return
      }
      if (record.wallYear != 0 && record.wallYear < record.foundedYear) {
        fail(
          "history is self consistent",
          "settlement ${record.index} was walled in ${record.wallYear} before it existed"
        )
        return
      }
    }

    for (civ in chronicle.civs) {
      if (civ.foundedYear !in chronicle.span) {
        fail("history is self consistent", "civ ${civ.index} founded in ${civ.foundedYear}")
        return
      }
      if (civ.technology < 0.0 || civ.technology > 1.0) {
        fail("history is self consistent", "civ ${civ.index} has technology ${civ.technology}")
        return
      }

      /*
       * A sworn people has an oath in its span, and an unsworn one has no oath year at all.
       *
       * Both halves catch a real shape of mistake rather than an impossible one. `sworn` and `swornYear` are two
       * fields that have to move together, set in two places - the first oath and a schism - so the failure mode
       * is one being written without the other, which downstream reads as a people who have believed something
       * since the year zero.
       */
      if (civ.sworn == null && civ.swornYear != 0) {
        fail(
          "history is self consistent",
          "civ ${civ.index} holds no Order but swore in ${civ.swornYear}"
        )
        return
      }
      if (civ.sworn != null && civ.swornYear !in chronicle.span) {
        fail(
          "history is self consistent",
          "civ ${civ.index} swore to ${civ.sworn} in ${civ.swornYear}, outside ${chronicle.span}"
        )
        return
      }
    }

    /*
     * Every shrine names an Order, belongs to a civ, and went up while that civ held that Order.
     *
     * The last clause is the one that needs a check rather than a type: a shrine records the Order that raised
     * it and the civ records only the Order it holds *now*, so after a schism the two legitimately disagree -
     * which means the assertion cannot be "they match". What it can be is that the shrine's Order was one this
     * civ ever actually held, and the only record of that is the log. A shrine for an Order its founder never
     * swore to is a monument with no reason, and it is what a wrong `order` argument to `addSite` would produce.
     */
    for (site in chronicle.sitesOfKind(SiteKind.SHRINE)) {
      val order = site.faction
      if (order == null) {
        fail("history is self consistent", "shrine ${site.index} names no Order")
        return
      }
      val civ = site.civ.takeIf { it in chronicle.civs.indices }
      if (civ == null) {
        fail("history is self consistent", "shrine ${site.index} belongs to no civ (${site.civ})")
        return
      }
      val everHeld = chronicle.civs[civ].sworn == order ||
          chronicle.eventsOf(Actor(ActorType.CIV, civ)).any {
            (it.kind == EventKind.ORDER_SWORN || it.kind == EventKind.ORDER_SCHISM) &&
                it.detail.contains(order.label)
          }
      if (!everHeld) {
        fail(
          "history is self consistent",
          "shrine ${site.index} was raised for ${order.shortForm} by civ $civ, which never held it"
        )
        return
      }
    }
  }

  /** A world with room for two peoples has had two: one people alone never goes to war. */
  private fun checkTheWorldHasHadTwoPeoples(
    generated: GeneratedWorld,
    fail: (String, String) -> Unit
  ) {
    val chronicle = generated.world.chronicle
    if (chronicle.settlements.size < 2) return

    if (chronicle.civs.size < 2) {
      fail(
        "the world has had two peoples",
        "${chronicle.settlements.size} settlement sites but only ${chronicle.civs.size} civ ever existed"
      )
    }
  }

  /** At least one world boss lives, no boss wakes twice, and each one's story ends at a site that names it. */
  private fun checkWorldBossesHoldTogether(
    generated: GeneratedWorld,
    fail: (String, String) -> Unit
  ) {
    val monsters = generated.world.chronicle.monsters
    if (monsters.isEmpty()) return

    if (monsters.none { it.alive }) {
      fail("world bosses hold together", "all ${monsters.size} world bosses were slain")
      return
    }
    if (monsters.map { it.boss }.distinct().size != monsters.size) {
      fail("world bosses hold together", "a world boss woke twice: ${monsters.map { it.boss }}")
      return
    }
    for (monster in monsters) {
      if (generated.world.chronicle.sites.getOrNull(monster.site)?.monster != monster.index) {
        fail("world bosses hold together", "${monster.boss} ends at site ${monster.site}, which does not name it")
        return
      }
    }
  }

  /** Gods are of distinct domains, patrons are real gods, and every cult has the sanctuary that names it. */
  private fun checkGodsAndCultsHoldTogether(
    generated: GeneratedWorld,
    fail: (String, String) -> Unit
  ) {
    val chronicle = generated.world.chronicle
    val domains = chronicle.deities.map { it.domain }
    if (domains.size != domains.distinct().size) {
      fail("gods and cults hold together", "two gods share a domain: $domains")
      return
    }

    val patrons = chronicle.civs.map { it.patron } + chronicle.settlements.filter { it.wasFounded }.map { it.patron }
    patrons.firstOrNull { it !in chronicle.deities.indices && chronicle.deities.isNotEmpty() }?.let {
      fail("gods and cults hold together", "a people or town serves god $it, which does not exist")
      return
    }

    for (cult in chronicle.cults) {
      val sanctuary = chronicle.sites.getOrNull(cult.sanctuary)
      if (sanctuary?.kind != SiteKind.SANCTUARY || sanctuary.cult != cult.index) {
        fail("gods and cults hold together", "cult ${cult.index} has no sanctuary of its own")
        return
      }
    }
  }

  /** Parents rise before their children, spouses name each other, houses name real founders, and one ruler reigns. */
  private fun checkFamiliesHoldTogether(
    generated: GeneratedWorld,
    fail: (String, String) -> Unit
  ) {
    val chronicle = generated.world.chronicle
    val figures = chronicle.figures

    for (figure in figures) {
      val parent = figures.getOrNull(figure.parent)
      if (figure.parent >= 0 && (parent == null || parent.birthYear >= figure.birthYear)) {
        fail(
          "families hold together",
          "figure ${figure.index} rose in ${figure.birthYear}, but its parent ${figure.parent} did not rise before"
        )
        return
      }
      if (figure.spouse >= 0 && figures.getOrNull(figure.spouse)?.spouse != figure.index) {
        fail(
          "families hold together",
          "figure ${figure.index} names spouse ${figure.spouse}, who does not name it back"
        )
        return
      }
      if (figure.dynasty !in -1 until chronicle.dynasties.size) {
        fail(
          "families hold together",
          "figure ${figure.index} belongs to house ${figure.dynasty}, which does not exist"
        )
        return
      }
    }

    for (house in chronicle.dynasties) {
      if (figures.getOrNull(house.founder)?.dynasty != house.index) {
        fail("families hold together", "house ${house.index} names founder ${house.founder}, who is not of it")
        return
      }
    }

    val rulersByCiv = figures.filter { it.role == FigureRole.RULER && it.deathYear == 0 }
      .groupingBy { it.civ }
      .eachCount()
    rulersByCiv.filterValues { it > 1 }.keys.firstOrNull()?.let {
      fail("families hold together", "civ $it has ${rulersByCiv[it]} living rulers")
    }
  }

  /**
   * Every battle names the battlefield it was fought on, and the fields count exactly the battles. Battles are
   * above the pruning floor, so none is missing from the log.
   */
  private fun checkEveryBattleHasItsField(
    generated: GeneratedWorld,
    fail: (String, String) -> Unit
  ) {
    val chronicle = generated.world.chronicle
    val battles = chronicle.events.filter { it.kind == EventKind.BATTLE }

    for (battle in battles) {
      val site = battle.actors.firstOrNull { it.type == ActorType.SITE }?.let { chronicle.sites.getOrNull(it.index) }
      if (site?.kind != SiteKind.BATTLEFIELD) {
        fail("every battle has its field", "battle ${battle.id} in ${battle.year} names no battlefield")
        return
      }
    }

    val counted = chronicle.sites.filter { it.kind == SiteKind.BATTLEFIELD }.sumOf { it.battles }
    if (counted != battles.size) {
      fail("every battle has its field", "the battlefields count $counted battles, the log ${battles.size}")
    }
  }

  /**
   * Nothing happens to a settlement before it was founded or after it emptied.
   *
   * The invariant that makes the log usable as a story. An event outside its subject's lifetime reads as a
   * plague in a town nobody had built yet, and once one exists the log stops being trustworthy for anything -
   * so this is checked over every event rather than sampled.
   *
   * The two exemptions are the founding itself and whatever emptied the place, which are the boundary events
   * and are *at* the boundary rather than inside it.
   */
  private fun checkEventsRespectSettlementLifetimes(
    generated: GeneratedWorld,
    fail: (String, String) -> Unit
  ) {
    val chronicle = generated.world.chronicle

    for (event in chronicle.events) {
      for (actor in event.actors) {
        if (actor.type != ActorType.SETTLEMENT) continue
        val record = chronicle.settlements.getOrNull(actor.index) ?: continue

        if (event.year == record.foundedYear || event.year == record.abandonedYear) continue

        if (!record.wasFounded || event.year < record.foundedYear) {
          fail(
            "events respect settlement lifetimes",
            "event ${event.id} in ${event.year} names settlement ${actor.index}, founded ${record.foundedYear}"
          )
          return
        }
        if (record.isRuin && event.year > record.abandonedYear) {
          fail(
            "events respect settlement lifetimes",
            "event ${event.id} in ${event.year} names settlement ${actor.index}, empty since ${record.abandonedYear}"
          )
          return
        }
      }
    }
  }

  /**
   * Every cause an event cites, and every event a thread stays open since, survived the pruner.
   *
   * The pruner promises this - it takes the transitive closure over causes after choosing what to keep - and
   * this is that promise asserted. A dangling cause id is a provenance chain with a hole in it, and the
   * symptom is a tool throwing rather than a world looking wrong, which is the kind of bug that surfaces in
   * front of somebody else.
   */
  private fun checkNoEventCitesAPrunedCause(
    generated: GeneratedWorld,
    fail: (String, String) -> Unit
  ) {
    val chronicle = generated.world.chronicle
    val present = chronicle.events.mapTo(HashSet()) { it.id }

    for (event in chronicle.events) {
      for (cause in event.causes) {
        if (cause !in present) {
          fail("no event cites a pruned cause", "event ${event.id} cites ${cause}, which was pruned")
          return
        }
      }
    }
    for (thread in chronicle.threads) {
      if (thread.since !in present) {
        fail("no event cites a pruned cause", "a ${thread.kind} thread cites ${thread.since}, which was pruned")
        return
      }
    }
  }

  /**
   * An artifact's provenance runs forwards in time and ends somewhere that exists.
   *
   * Both halves matter for the same reason: the chain is the thing a quest is mined from, and a chain that
   * goes backwards or ends at site -1 is a quest that cannot be written.
   */
  private fun checkArtifactChainsAreOrdered(
    generated: GeneratedWorld,
    fail: (String, String) -> Unit
  ) {
    val chronicle = generated.world.chronicle

    for (relic in chronicle.artifacts) {
      var previous = Int.MIN_VALUE
      for (event in chronicle.provenanceOf(relic.index)) {
        if (event.year < previous) {
          fail(
            "artifact chains are ordered",
            "artifact ${relic.index} goes from year $previous back to ${event.year}"
          )
          return
        }
        previous = event.year
      }

      if (relic.restingSite >= 0 && relic.restingSite >= chronicle.sites.size) {
        fail("artifact chains are ordered", "artifact ${relic.index} rests at site ${relic.restingSite}")
        return
      }
      if (relic.forgedBy !in chronicle.figures.indices) {
        fail("artifact chains are ordered", "artifact ${relic.index} was forged by nobody")
        return
      }
    }
  }

  /** An artifact lying at a site is in exactly one treasure cache of that site, and no cache holds any other. */
  private fun checkEveryRestingArtifactCanBeDugUp(
    generated: GeneratedWorld,
    fail: (String, String) -> Unit
  ) {
    val name = "every resting artifact can be dug up"
    val cachesByArtifact = generated.world.features.all()
      .filter { it.kind == FeatureKind.TREASURE_CACHE }
      .filterIsInstance<PointMarker>()
      .filter { it.attribute(TreasureChannels.ARTIFACT) >= 0.0 }
      .groupBy { it.attribute(TreasureChannels.ARTIFACT).toInt() }

    val resting = generated.world.chronicle.artifacts.filter { it.unclaimed && it.restingSite >= 0 }
    for (relic in resting) {
      val caches = cachesByArtifact[relic.index].orEmpty()
      if (caches.size != 1) {
        fail(name, "artifact ${relic.index} rests at site ${relic.restingSite} and lies in ${caches.size} caches")
        return
      }
      val cacheSite = caches.single().attribute(TreasureChannels.SITE).toInt()
      if (cacheSite != relic.restingSite) {
        fail(name, "artifact ${relic.index} rests at site ${relic.restingSite}, its cache lies at site $cacheSite")
        return
      }
    }

    val notResting = cachesByArtifact.keys - resting.map { it.index }.toSet()
    if (notResting.isNotEmpty()) {
      fail(name, "caches hold artifacts $notResting, which rest at no site")
    }
  }

  /** Today an artifact is carried, kept in a standing town, or lies at a site: never two of these. */
  private fun checkArtifactsHaveOneKeeper(
    generated: GeneratedWorld,
    fail: (String, String) -> Unit
  ) {
    val chronicle = generated.world.chronicle

    for (relic in chronicle.artifacts) {
      val keepers = listOf(relic.holder >= 0, relic.keptAt >= 0, relic.restingSite >= 0).count { it }
      if (keepers > 1) {
        fail("artifacts have one keeper", "artifact ${relic.index} has $keepers keepers")
        return
      }
      val town = chronicle.settlements.getOrNull(relic.keptAt)
      if (relic.keptAt >= 0 && (town == null || town.isRuin || !town.wasFounded)) {
        fail("artifacts have one keeper", "artifact ${relic.index} is kept in settlement ${relic.keptAt}, which is gone")
        return
      }
      val holder = chronicle.figures.getOrNull(relic.holder)
      if (relic.holder >= 0 && (holder == null || holder.deathYear != 0)) {
        fail("artifacts have one keeper", "artifact ${relic.index} is held by figure ${relic.holder}, who is dead")
        return
      }
    }
  }

  /**
   * Every ruin marker corresponds to a settlement the log says was emptied, and vice versa.
   *
   * **Both residue kinds**, and the list is what makes this correct rather than a coincidence: an abandonment
   * leaves a `RUIN` unless it was an eruption, which leaves an `ASH_RUIN` instead. Counting only `RUIN` came up
   * short the moment eruptions started producing the other kind, and it came up short *quietly* on the seeds with
   * no volcano near a town - which is exactly the shape of failure that gets shipped. Any future cause that leaves
   * its own kind of residue has to be added here too.
   */
  private fun checkEveryRuinHasAnEvent(generated: GeneratedWorld, fail: (String, String) -> Unit) {
    val chronicle = generated.world.chronicle
    if (chronicle.events.isEmpty()) return

    val ruinSites = RESIDUE_KINDS.flatMap { chronicle.sitesOfKind(it) }
    for (site in ruinSites) {
      val record = chronicle.settlements.getOrNull(site.settlement)
      if (record == null || !record.isRuin) {
        fail("every ruin has an event", "${site.kind} site ${site.index} names settlement ${site.settlement}")
        return
      }
    }

    val ruinedSettlements = chronicle.settlements.count { it.isRuin }
    if (ruinSites.size != ruinedSettlements) {
      fail(
        "every ruin has an event",
        "$ruinedSettlements settlements were emptied but there are ${ruinSites.size} ruin sites " +
            "(${RESIDUE_KINDS.joinToString { "$it=" + chronicle.sitesOfKind(it).size }})"
      )
    }
  }

  /**
   * Caves are where the rock dissolves, under a roof, and enterable.
   *
   * Four claims, reported separately so a failure names which one - the four fail for entirely different
   * reasons and fixing the wrong one is a wasted afternoon.
   *
   * - **Every system has a way in.** The stage discards a candidate that grows no gallery reaching daylight,
   *   so this holds *by construction* and can therefore be asserted on every seed rather than pinned to a
   *   lucky one. If it ever fails, the acceptance rule has been softened and the world has caves nobody can
   *   reach - complete, tested, and never reached, with a nicer excuse.
   * - **A passage is in soluble rock.** The whole claim that caves are lithology-driven rather than sprinkled,
   *   and the only way to falsify it. Checked against the *shared* `Stratigraphy`, so the stage and the
   *   materialiser cannot be tested against different rock.
   * - **A passage keeps its roof**, away from its mouth. Deliberately stated against the coarse raster with no
   *   tolerance parameter: the stage clamps against exactly that, so a violation means the clamp is gone, not
   *   that a number wants adjusting. The chunk tier's own guard against the *fine* surface cannot be checked
   *   here - it is per column and this is per station - which is what `VoxelSeamCheck` and the section view
   *   are for.
   * - **An entrance is on dry land.** A mouth under a lake is a mouth nothing may open: the carve refuses it,
   *   so a cave whose only entrance is submerged is a cave with no entrance at all.
   */
  private fun checkCavesAreWellFormed(generated: GeneratedWorld, fail: (String, String) -> Unit) {
    val all = generated.world.features.all()
    val systems = all.filter { it.kind == FeatureKind.CAVE_SYSTEM }.filterIsInstance<PointMarker>()
    if (systems.isEmpty()) return

    val elevation = generated.world.layers[LayerId.ELEVATION] as? FloatLayer ?: return
    val waterLevel = generated.world.layers[LayerId.WATER_LEVEL] as? FloatLayer ?: return
    val lakeId = generated.world.layers[LayerId.LAKE_ID] as? IntLayer ?: return
    val seaLevel = generated.config.seaLevel
    val strata = generated.materializer.strata

    val entrances = all.filter { it.kind == FeatureKind.CAVE_ENTRANCE }.filterIsInstance<PointMarker>()
    val withEntrance = HashSet<Int>()
    for (entrance in entrances) {
      val system = runCatching { entrance.attribute(CaveChannels.SYSTEM).toInt() }.getOrNull() ?: continue
      withEntrance.add(system)

      val ground = elevation.sampleBilinear(entrance.position.x, entrance.position.y)
      if (ground <= seaLevel) {
        fail("cave entrances are on dry land", "system $system opens at ${ground.toInt()} m, under the sea")
        return
      }
      val water = SurfaceSampler.standingWaterAt(lakeId, waterLevel, seaLevel, entrance.position.x, entrance.position.y)
      if (water > ground) {
        fail("cave entrances are on dry land", "system $system opens under a lake standing at ${water.toInt()} m")
        return
      }
    }

    for (system in systems) {
      val index = runCatching { system.attribute(CaveChannels.SYSTEM).toInt() }.getOrNull() ?: continue
      if (index !in withEntrance) {
        fail("every cave system has an entrance", "system $index has no way in")
        return
      }
    }

    for (feature in all) {
      if (feature.kind != FeatureKind.CAVE_PASSAGE) continue
      val passage = feature as? MarkerFeature ?: continue
      val stations = passage.stations ?: continue
      val floorChannel = runCatching { stations.channel(CaveChannels.FLOOR) }.getOrNull() ?: continue
      val heightChannel = stations.channel(CaveChannels.HEIGHT)

      for (i in 0 until passage.centerline.vertexCount) {
        val at = passage.centerline.points[i]
        val floor = stations.valueAt(floorChannel, i)
        val height = stations.valueAt(heightChannel, i)

        // Sampled at the middle of the void rather than at the floor. The floor sits on a bedding plane and
        // an elevation exactly on a bed boundary belongs to whichever bed the division rounds into - which is
        // a real bug this caught once already, and would make the check itself unreliable here.
        val rock = strata.columnAt(at.x, at.y).rockAt(floor + height * 0.5)
        if (rock !in Stratigraphy.SOLUBLE) {
          fail(
            "cave passages are in soluble rock",
            "${feature.id} station $i at ${floor.toInt()} m is in $rock"
          )
          return
        }

        // Near the mouth the roof is *meant* to be gone, so the stations around it are exempt. Measured
        // against every entrance rather than only its own system's, which is conservative in the safe
        // direction: it can excuse a station it should have checked, never fail one it should not have.
        if (entrances.any { it.position.distanceTo(at) < CAVE_MOUTH_EXEMPTION }) continue

        val coarse = elevation.sampleBilinear(at.x, at.y)
        if (floor + height >= coarse) {
          fail(
            "cave passages keep their roof",
            "${feature.id} station $i has its roof at ${(floor + height).toInt()} m " +
                "under ground at ${coarse.toInt()} m"
          )
          return
        }
      }
    }
  }

  /** How close to a mouth a passage station may be before the roof claim stops applying, in metres. */
  private const val CAVE_MOUTH_EXEMPTION = 60.0

  /** Cells of one kind below which its mean says more about the sample than about the world. */
  private const val MIN_CELLS_TO_JUDGE = 200

  /**
   * Mean canopy cover a world's forest biomes must reach.
   *
   * Well under what they measure - the reference world runs several times this - because the number it
   * guards against is zero. It is the tripwire for a vegetation stage that runs and produces nothing, not a
   * pin on the tuning.
   */
  private const val MIN_FOREST_COVER = 0.06

  /** How much of a forest's canopy grassland and steppe may have before the two are not distinguishable. */
  private const val MAX_OPEN_SHARE_OF_FOREST = 0.5

  /**
   * How much more wooded a stand's own cell must be than the average over all land.
   *
   * Only just above one, because it is a tripwire rather than a pin: what it guards against is a placement
   * pass that scatters stands over any land at all, which would land them at the average by construction.
   */
  private const val STAND_COVER_MARGIN = 1.5

  /**
   * Stands whose advertised capacity is checked against the props actually emitted.
   *
   * Each one materialises the column heights of every chunk its disc covers - a 400 m radius over 32 m chunks
   * is about 625 chunks - so this is the expensive check in the file and the sample is deliberately small.
   */
  private const val CAPACITY_SAMPLES = 3

  /**
   * Chunks read per axis, per stand, under [PropScan.SAMPLED]: 64 of a disc's roughly 676.
   *
   * Measured rather than chosen. Over 44 stands in five worlds a sample this size read between 0.85 and 1.18 of
   * the exhaustive count, where four per axis ranged from 0.51 to 1.45 - too loose against a band whose floor is
   * 0.4. The sample is the middle chunk of each equal stratum, not a lattice from the box's own corner: that was
   * tried first and read 0.5 to 0.8 of the truth, because its outer rows sit on the corners of the disc's
   * bounding square, where there is no wood, and were each weighted as a whole stratum.
   */
  private const val CAPACITY_CHUNKS_ACROSS = 8

  /**
   * Chunks the sampled yard scan reads, out of those a building's yard actually reaches into.
   *
   * Each one is a props build with a whole town's footprints in its query, which is what makes this check dear.
   */
  private const val YARD_CHUNK_BUDGET = 100

  /**
   * How far the emitted tree count may sit from what the stands advertised.
   *
   * Wide on purpose. The advertisement is an expectation over a clumped process and a handful of discs is a
   * small sample of it, so this is a guard against being wrong by a *factor* - an entity lattice moving on one
   * side only, or a capacity formula built on cover instead of density - and not against being wrong by a
   * fifth.
   */
  private const val CAPACITY_MIN_RATIO = 0.4
  private const val CAPACITY_MAX_RATIO = 2.5

  /** Chunks sampled per axis when checking prop placement. Each one is a full column-heights build. */
  private const val PROP_PLACEMENT_SAMPLES = 6

  /**
   * Metres outside a pond's ring at which the ground is sampled, looking for a wall of water.
   *
   * Far enough out that the ring's own carve has eased off - the pond's `shore` is fourteen metres - and
   * close enough in that it is still the pond's shoreline rather than the hillside behind it. It is also
   * larger than the producer's own eight-metre march step, so it is genuinely outside the last column the
   * producer looked at rather than inside it.
   */
  /** Outward normal of a counter-clockwise ring edge: its tangent turned clockwise. */
  private fun outwardOf(from: Vec2d, to: Vec2d): Vec2d {
    val edge = (to - from).normalized()
    return Vec2d(edge.y, -edge.x)
  }

  /**
   * Metres a road's running surface may sit from the ground before it is a defect.
   *
   * Set from what the geometry legitimately produces rather than from what looks tidy. Between two stations
   * the spline follows a chord over sixty metres of ground that carries up to fifteen metres of sub-cell
   * detail, and a road stamped across a ridge crest is genuinely below it at the middle. Twelve metres is
   * comfortably above that and an order of magnitude below the failure it exists to catch, which ran to two
   * hundred and sixty.
   */
  private const val ROAD_OFF_GRADE_TOLERANCE = 12.0

  /** Buildings a town needs before its streets are worth asserting. Below this it is a farmstead cluster. */
  private const val MIN_BUILDINGS_FOR_STREETS = 20

  /** Metres of street such a town must have. One `StreetParams.segmentLength` is 34 m, so this is a few. */
  private const val MIN_STREET_METRES = 120.0

  /** Kinds that cut or fill the ground and are emitted after the ponds are placed. See the shore check. */
  private val RESHAPES_THE_GROUND = setOf(
    FeatureKind.ROAD,
    FeatureKind.STREET,
    FeatureKind.SETTLEMENT_GRADING,
    FeatureKind.BRIDGE
  )

  /**
   * [RESHAPES_THE_GROUND] less `SETTLEMENT_GRADING`, for the river bank check only.
   *
   * Roads ford a channel and streets are kept off one, so where either lands beside a river it is a narrow
   * strip that genuinely re-cuts the bank. A grading disc is not: it is up to 1.3 km across, and skipping it
   * skipped every bank in every town - which is exactly where a terrace cut below the water line stood the
   * river up as a slab with sheer sides. The grading now holds itself to the rivers it contains (see
   * `SettlementStage.gradingFor`), so the check holds it to that too.
   */
  private val RECUTS_A_RIVER_BANK = setOf(
    FeatureKind.ROAD,
    FeatureKind.STREET,
    FeatureKind.BRIDGE
  )

  private const val SHORE_PROBE = 14.0

  /**
   * Kinds that cut the ground and are produced *after* the rivers are, so hydrology cannot have seen them.
   *
   * The same exemption [checkPondsHoldWaterWithoutAWall] makes for [RESHAPES_THE_GROUND], on the same
   * principle and one stage earlier: a producer can only be held to the surface that existed when it ran.
   * A river cuts its bed against everything up to and including the glacial stage - which it declares, and
   * which is why a trough floor *is* its business - and then an oxbow is abandoned beside it, a delta
   * spreads at its mouth and a fan buries its bank. Those are the lake and sediment stages' output, and
   * holding the channel to ground they lowered afterwards would be asking it to predict them.
   */
  /**
   * Kinds that pile ground up rather than cut it, blended `ADD`.
   *
   * See the note beside `raisers`. Kept separate from [AFTER_HYDROLOGY] because the reason differs: those
   * are features the producer could not have seen, and these are ones it saw and graded itself onto.
   */
  private val RAISES_THE_GROUND = setOf(FeatureKind.MORAINE)

  private val AFTER_HYDROLOGY = setOf(
    FeatureKind.OXBOW_LAKE,
    FeatureKind.LAKE,
    FeatureKind.DELTA,
    FeatureKind.ALLUVIAL_FAN
  )

  /** Stations between bank probes. The bed is a running minimum over a smooth field, so neighbours agree. */
  private const val BANK_PROBE_STRIDE = 5

  /**
   * Metres outside the wetted edge at which a river's bank is probed.
   *
   * Two metres, not the ponds' [SHORE_PROBE] of fourteen, and the difference is the whole meaning of the
   * check. Containment is a claim about the **bank**: the ground at the channel's edge stands above the
   * water in it. Fourteen metres out is a claim about the *landform*, and a river running along an
   * escarpment fails that one while being perfectly well contained - measured at fourteen, eleven of
   * twelve sweep worlds reported a violation, the worst of them a river with ground 386 m below it to one
   * side, which is a cliff rather than a wall of water.
   *
   * Inside `HydrologyParams.bankContainment`, so it lands on ground the corridor probe actually saw. That
   * does not make the check tautological: what it asserts is that the profile and the `MIN` blend deliver
   * at the bank line what the bed derivation promised, and it fails loudly against the defect it was
   * written for - a bed taken from the kilometre raster is unrelated to the ground two metres off the
   * channel, so the water stood over it by however far the detail noise had dipped.
   */
  private const val RIVER_BANK_PROBE = 2.0

  /**
   * Bank-probe reach as a share of channel width, where that is wider than [RIVER_BANK_PROBE].
   *
   * Sized to clear `HydrologyParams.bankRoughness`, which is 0.12 of the width, and kept inside
   * `HydrologyParams.bankContainment` so the probe still lands on ground the corridor was measured over.
   */
  private const val BANK_WOBBLE_SHARE = 0.15

  /**
   * Metres of water a river may stand above the ground just outside its bank before it counts as a wall.
   *
   * A quarter of the ponds' [MAX_SHORE_WALL], because the two promise different things. A pond's waterline
   * is *solved* against a profile and a couple of metres of mismatch is expected. A river's is
   * *constructed*: the bed is the corridor's own lowest ground, so at the bank line the ground is the bed
   * and the water sits `depth * HydrologyParams.channelFreeboard` under it - half a metre at the depth
   * floor, and more on anything larger.
   *
   * **Six metres is not that half-metre, and the gap between them is a known residual rather than slack.**
   * Two things eat into the margin. The bed and the water are separate Catmull-Rom channels that need not
   * stay exactly parallel between stations, which is worth a few tenths. The rest is real: on a 600 km
   * world - `WorldSizeSanityTest`'s, seed 105 - a reach comes back with its bank stepping about five
   * metres down within two metres of the channel edge. The corridor probe reads the *carved* surface, so
   * where a feature stands the ground up under the channel and not beside it, the bed grades to what the
   * probe saw and the land next to it is lower. Moraines are the clearest case and are skipped by name;
   * this one is not a moraine and is not yet explained.
   *
   * What the number is chosen against is the defect the check exists for. Before the bed was probed at
   * all, violations ran from 4 m to 386 m and the median was in the tens; at six metres this still catches
   * that class outright while not failing on the residual above. **Tighten it to one metre and the sweep
   * goes red on the 600 km world** - which is the honest state of things, and the reason this paragraph
   * says so rather than the constant quietly saying nothing.
   */
  private const val MAX_RIVER_BANK_WALL = 6.0

  /**
   * Metres of water a pond may stand above the ground just outside its ring before it counts as a wall.
   *
   * Not zero. The ring is a polygon of two dozen vertices around a shore that the detail noise wobbles by a
   * metre or two, and the producer solves the waterline against the trough profile rather than against the
   * finished terrain, so a small mismatch is expected and harmless. What this catches is the structural
   * version: a ring sized from the wrong quantity, which put the boundary hundreds of metres inside the
   * waterline and left a step tens of metres tall.
   */
  private const val MAX_SHORE_WALL = 4.0

  /**
   * No structural marker reaches further than the margin chunk generation queries with.
   *
   * The tripwire promised by [ChunkMaterializer.MARKER_MARGIN]. A point marker has no extent, so chunk
   * generation finds it by expanding the chunk's own bounds by a fixed margin - and a ruin field or an
   * orebody wider than that margin is simply absent from every chunk further away than it, which materialises
   * as a ruin with a dead straight edge down one side. The two numbers live in sibling packages that may not
   * call into each other, so this is what keeps them in step.
   */
  private fun checkStructuralMarkersFitTheQueryMargin(
    generated: GeneratedWorld,
    fail: (String, String) -> Unit
  ) {
    // A new kind must be added here or it is exempt from the margin check *by accident* - this is an explicit
    // list, not "every marker with a radius", so forgetting a kind is silent. The channel is named per kind
    // because a cave mouth is not a site and carries its own; a kind that names a channel it does not have is
    // now a failure rather than a skip, which is what the `?: continue` here used to make it.
    val structural = mapOf(
      FeatureKind.RUIN to SiteChannels.RADIUS,
      FeatureKind.ASH_RUIN to SiteChannels.RADIUS,
      FeatureKind.BATTLEFIELD to SiteChannels.RADIUS,
      FeatureKind.TOMB to SiteChannels.RADIUS,
      FeatureKind.MONUMENT to SiteChannels.RADIUS,
      FeatureKind.MINE to SiteChannels.RADIUS,
      FeatureKind.MONASTERY to SiteChannels.RADIUS,
      FeatureKind.FORT to SiteChannels.RADIUS,
      FeatureKind.LIGHTHOUSE to SiteChannels.RADIUS,
      FeatureKind.CAVE_HOARD to SiteChannels.RADIUS,
      // The widest structural marker there is, at 260 m against a 320 m margin - so this is the one entry in
      // this map that is anywhere near binding, and the one that would actually catch somebody widening a site.
      FeatureKind.WOUND to SiteChannels.RADIUS,
      FeatureKind.SHRINE to SiteChannels.RADIUS,
      FeatureKind.SANCTUARY to SiteChannels.RADIUS,
      FeatureKind.SEAL to SiteChannels.RADIUS,
      FeatureKind.LAIR to SiteChannels.RADIUS,
      FeatureKind.CAVE_ENTRANCE to CaveChannels.MOUTH,
      FeatureKind.ATONEMENT_SHRINE to AtonementShrineChannels.RADIUS
    )

    for (feature in generated.world.features.all()) {
      val channel = structural[feature.kind] ?: continue
      val marker = feature as? PointMarker ?: continue
      val radius = runCatching { marker.attribute(channel) }.getOrNull()
      if (radius == null) {
        fail(
          "structural markers fit the query margin",
          "${feature.kind} ${feature.id} carries no '$channel' channel, so its reach cannot be checked"
        )
        return
      }

      if (radius > ChunkMaterializer.MARKER_MARGIN) {
        fail(
          "structural markers fit the query margin",
          "${feature.kind} ${feature.id} reaches ${radius.toInt()} m, " +
              "past the ${ChunkMaterializer.MARKER_MARGIN.toInt()} m chunk query margin"
        )
        return
      }
    }
  }

  // --- Step 8: towns --------------------------------------------------------------------------------

  /**
   * Every building names a settlement that stands, and stands inside it.
   *
   * Inside its *tier's* footprint rather than inside the built radius, because the built radius is derived
   * from the present population and a building placed when the town was larger is legitimately outside it.
   * What this catches is a building attributed to the wrong settlement, which the join on
   * [SettlementChannels.INDEX] makes possible in exactly one way - an index that shifted between two stages.
   */
  private fun checkBuildingsBelongToTheirSettlement(
    generated: GeneratedWorld,
    fail: (String, String) -> Unit
  ) {
    val chronicle = generated.world.chronicle
    val sites = generated.world.features.all()
      .filter { it.kind == FeatureKind.SETTLEMENT }
      .filterIsInstance<PointMarker>()
      .associateBy { it.attribute(SettlementChannels.INDEX).toInt() }

    for (feature in generated.world.features.all()) {
      if (feature.kind != FeatureKind.BUILDING) continue
      val building = feature as? FootprintFeature ?: continue
      val index = building.attribute(BuildingChannels.SETTLEMENT).toInt()

      val site = sites[index]
      if (site == null) {
        fail("buildings belong to their settlement", "building ${feature.id} names settlement $index")
        return
      }

      val tier = SettlementTier.entries[site.attribute(SettlementChannels.TIER).toInt()]
      val away = building.center.distanceTo(site.position)
      if (away > tier.footprintRadius) {
        fail(
          "buildings belong to their settlement",
          "building ${feature.id} is ${away.toInt()} m from settlement $index, a $tier"
        )
        return
      }

      if (chronicle.events.isNotEmpty()) {
        val record = chronicle.settlements.getOrNull(index)
        if (record == null || !record.wasFounded || record.isRuin) {
          fail(
            "buildings belong to their settlement",
            "building ${feature.id} stands in settlement $index, which history never left standing"
          )
          return
        }
      }
    }
  }

  /**
   * Nothing is built in water: no building, no street, no wall - and no field is sown in the sea or a lake.
   *
   * The most visible possible failure of the layout, and one the buildable test is meant to prevent - so what
   * this really checks is that the test was consulted everywhere rather than only where it was convenient.
   */
  private fun checkNothingIsBuiltInWater(generated: GeneratedWorld, fail: (String, String) -> Unit) {
    val water = generated.world.layers.require<FloatLayer>(LayerId.WATER_LEVEL)
    val metres = water.region.resolution.metresPerCell

    fun wet(x: Double, y: Double): Boolean {
      val cellX = Math.floor(x / metres).toInt()
      val cellY = Math.floor(y / metres).toInt()
      return water.region.contains(cellX, cellY) && !water[cellX, cellY].isNaN()
    }

    val shoreline = Shoreline(
      generated.world.layers.require(LayerId.ELEVATION),
      water,
      generated.world.layers.require(LayerId.LAKE_ID),
      generated.base,
      generated.config.seaLevel,
      generated.world.features.all(),
    )

    for (feature in generated.world.features.all()) {
      when (feature.kind) {
        FeatureKind.FIELD -> {
          val field = feature as? AreaFeature ?: continue
          if (field.ring.vertices.any { !shoreline.isDry(it.x, it.y) }) {
            fail("nothing is built in water", "field ${feature.id} is sown in water")
            return
          }
        }

        FeatureKind.BUILDING -> {
          val building = feature as? FootprintFeature ?: continue
          if (wet(building.center.x, building.center.y)) {
            fail("nothing is built in water", "building ${feature.id} stands in water")
            return
          }
        }

        FeatureKind.STREET, FeatureKind.TOWN_WALL -> {
          for (line in feature.outline()) {
            for (point in line.points) {
              if (wet(point.x, point.y)) {
                fail("nothing is built in water", "${feature.kind} ${feature.id} runs through water")
                return
              }
            }
          }
        }

        else -> Unit
      }
    }
  }

  /**
   * A settlement with walls has at least one gate.
   *
   * Cheap and catastrophic when false: the wall is emitted as the stretches *between* gates, so a circuit with
   * no gate is a sealed ring of masonry round a town, which nothing can walk into or out of.
   */
  private fun checkWalledSettlementsHaveAGate(
    generated: GeneratedWorld,
    fail: (String, String) -> Unit
  ) {
    val walls = generated.world.features.all().filter { it.kind == FeatureKind.TOWN_WALL }
    if (walls.isEmpty()) return

    val gates = generated.world.features.all()
      .filter { it.kind == FeatureKind.GATE }
      .filterIsInstance<PointMarker>()

    val walled = walls.mapNotNull { wall ->
      (wall as? MarkerFeature)?.let {
        runCatching { it.stations!!.valueAt(it.channel(WallChannels.SETTLEMENT), 0).toInt() }.getOrNull()
      }
    }.toSet()

    val gated = gates.mapNotNull {
      runCatching { it.attribute(GateChannels.SETTLEMENT).toInt() }.getOrNull()
    }.toSet()

    val sealed = walled - gated
    if (sealed.isNotEmpty()) {
      fail("walled settlements have a gate", "settlements $sealed are walled with no way in")
    }
  }

  // --- Step 9: the economy ---------------------------------------------------------------------------

  /**
   * Every standing settlement's catchment yields something.
   *
   * Named explicitly in the architecture document's list of invariants - "every settlement has food access" -
   * and it earned its place: a resolution mistake in the catchment made every settlement in a test world read
   * zero, which downstream became a population that was a hundred percent farmers and still starving. Nothing
   * about the map looked wrong.
   */
  private fun checkEveryStandingSettlementCanEat(
    generated: GeneratedWorld,
    fail: (String, String) -> Unit
  ) {
    for (feature in generated.world.features.all()) {
      if (feature.kind != FeatureKind.SETTLEMENT_ECONOMY) continue
      val economy = feature as? PointMarker ?: continue

      val capacity = economy.attribute(EconomyChannels.FOOD_CAPACITY)
      if (capacity <= 0.0 || !capacity.isFinite()) {
        fail(
          "every settlement can eat",
          "settlement ${economy.attribute(EconomyChannels.INDEX).toInt()} has a food capacity of $capacity"
        )
        return
      }
    }
  }

  /** Employment by sector sums to the population, give or take rounding. */
  private fun checkEmploymentAddsUp(generated: GeneratedWorld, fail: (String, String) -> Unit) {
    val chronicle = generated.world.chronicle
    if (chronicle.events.isEmpty()) return

    val sectors = listOf(
      EconomyChannels.FARMERS, EconomyChannels.CRAFTERS, EconomyChannels.TRADERS,
      EconomyChannels.SERVANTS, EconomyChannels.ADMINISTRATORS, EconomyChannels.CLERGY,
      EconomyChannels.SOLDIERS
    )

    for (feature in generated.world.features.all()) {
      if (feature.kind != FeatureKind.SETTLEMENT_ECONOMY) continue
      val economy = feature as? PointMarker ?: continue

      val index = economy.attribute(EconomyChannels.INDEX).toInt()
      val population = chronicle.settlements.getOrNull(index)?.population ?: continue
      val employed = sectors.sumOf { economy.attribute(it).toInt() }

      // A handful either way: each sector's share is truncated and the remainder goes back to farming.
      if (Math.abs(employed - population) > EMPLOYMENT_TOLERANCE) {
        fail(
          "employment adds up",
          "settlement $index has $population people and $employed jobs"
        )
        return
      }
    }
  }

  /** Businesses name a real trade, a standing settlement, and sit somewhere in it. */
  private fun checkBusinessesAreWellFormed(generated: GeneratedWorld, fail: (String, String) -> Unit) {
    val chronicle = generated.world.chronicle

    for (feature in generated.world.features.all()) {
      if (feature.kind != FeatureKind.BUSINESS && feature.kind != FeatureKind.ROADSIDE_INN) continue
      val business = feature as? PointMarker ?: continue

      val type = business.attribute(BusinessChannels.TYPE).toInt()
      if (type !in BusinessCatalogue.ALL.indices) {
        fail("businesses are well formed", "${feature.kind} ${feature.id} has trade $type")
        return
      }

      val settlement = business.attribute(BusinessChannels.SETTLEMENT).toInt()
      if (settlement < 0) continue

      if (chronicle.events.isNotEmpty() && !chronicle.settlementStood(settlement, chronicle.presentYear)) {
        fail(
          "businesses are well formed",
          "${feature.kind} ${feature.id} trades in settlement $settlement, which does not stand"
        )
        return
      }
    }
  }

  /**
   * A roadside inn is beside a road and not inside a **standing** settlement.
   *
   * The whole point of one: it exists because there is nowhere else to stop. An inn that ended up inside a
   * town is one the town already had, counted twice.
   *
   * ### Standing, and it used to be every settlement site
   *
   * `EconomyStage.roadsideInns` skips near an `EconomyReader.Place`, and that reader joins `SETTLEMENT` to
   * `SETTLEMENT_HISTORY` and drops anything never founded, emptied, or down to no people. This check compared
   * against every `SETTLEMENT` marker on the map instead - so it asserted something the producer never
   * promised, and asserted the *worse* rule besides: an inn beside a ruin is not a duplicate of anything, it is
   * good worldbuilding, and a site nobody ever settled is a patch of grass.
   *
   * It went unnoticed because a false positive needs an inn to land within 150 m of a site that is not there.
   * A 200-seed sweep at 256 cells found exactly one, at 149 m, once history started emptying more towns. The
   * same mismatch - producer measuring one thing and invariant another - is on record in `SpawnerStage`'s home
   * ring, where the stage measured from the settlement centre and the check from the arrival point.
   */
  private fun checkRoadsideInnsAreOnTheRoad(generated: GeneratedWorld, fail: (String, String) -> Unit) {
    val inns = generated.world.features.all()
      .filter { it.kind == FeatureKind.ROADSIDE_INN }
      .filterIsInstance<PointMarker>()
    if (inns.isEmpty()) return

    val chronicle = generated.world.chronicle
    val sites = generated.world.features.all()
      .filter { it.kind == FeatureKind.SETTLEMENT }
      .filterIsInstance<PointMarker>()
      .filter { marker ->
        val index = runCatching { marker.attribute(SettlementChannels.INDEX).toInt() }.getOrNull()
        // No chronicle means no history stage ran, and then every placed site is as good as standing.
        index == null || chronicle.settlements.isEmpty() ||
            chronicle.settlementStood(index, chronicle.presentYear)
      }
    val roads = generated.world.features.all()
      .filter { it.kind == FeatureKind.ROAD }
      .filterIsInstance<PolylineFeature>()

    for (inn in inns) {
      val nearestRoad = roads.minOfOrNull { it.centerline.project(inn.position).distance } ?: Double.MAX_VALUE
      if (nearestRoad > INN_ROAD_TOLERANCE) {
        fail(
          "roadside inns are on the road",
          "inn ${inn.id} is ${nearestRoad.toInt()} m from the nearest road"
        )
        return
      }

      val nearestSettlement = sites.minOfOrNull { it.position.distanceTo(inn.position) } ?: Double.MAX_VALUE
      if (nearestSettlement < INN_SETTLEMENT_CLEARANCE) {
        fail(
          "roadside inns are on the road",
          "inn ${inn.id} is only ${nearestSettlement.toInt()} m from a standing settlement"
        )
        return
      }
    }
  }

  /**
   * A road's running surface is the ground it runs over.
   *
   * ### Why this needs an invariant and the river beds do not
   *
   * `checkRiverBedsDescend` above cannot fail: the bed channel is built as a running minimum, so it is
   * monotone by construction and the check restates the constructor. This one can, and did. A road is stamped
   * with [BlendMode.REPLACE] at a priority above the terrain, so its station elevations are not a request -
   * they are what the ground becomes for the width of the carriageway, and nothing downstream will notice if
   * they describe somewhere else. The failure that motivated this had a three-metre track sitting eighty
   * metres under the hillside it crossed, drawn as a slot canyon with vertical walls, and every other check in
   * this file passed on that world.
   *
   * ### Why roads and not streets
   *
   * A street is stamped over ground its own settlement has already regraded, so the surface it is entitled to
   * sit on is the base heightfield *plus* the grading feature - which is what `TownStage.Grading` hands it,
   * and it is not what this reads. Measured against the bare heightfield, seventeen of twenty-five reference
   * worlds report streets twelve to twenty-five metres out, and every one of them is the settlement's own cut
   * showing through rather than a street in the wrong place. Checking those properly means rebuilding that
   * grading reference here; until something does, saying nothing about streets beats saying something false.
   *
   * ### Why it samples between the stations and not on them
   *
   * On a station the answer is zero by construction - the producer sets the station elevation by asking this
   * same surface at this same point - so a check that lands there is `checkRiverBedsDescend` again: a
   * restatement of the constructor that cannot fail whatever the road is doing. Halfway between two stations
   * is where the profile is a *cubic spline over sixty metres of real ground* rather than a copy of it, and
   * it is also where the failure this exists to catch showed: the old nearest-cell sampler agreed with itself
   * at every station of an eighty-metre slot.
   *
   * That midpoint is also genuinely off the ground by a little, which is why the bound is
   * [ROAD_OFF_GRADE_TOLERANCE] rather than zero - see there for what sets it.
   */
  private fun checkRoadsLieOnTheGround(generated: GeneratedWorld, fail: (String, String) -> Unit) {
    for (feature in generated.world.features.all()) {
      if (feature.kind != FeatureKind.ROAD) continue
      val road = feature as? PolylineFeature ?: continue

      val surface = runCatching { road.stations.channel(Profiles.CHANNEL_SURFACE_ELEVATION) }
        .getOrNull() ?: continue
      val halfWidth = runCatching { road.stations.channel(Profiles.CHANNEL_HALF_WIDTH) }
        .getOrNull() ?: continue

      val line = road.centerline
      for (station in 0 until road.stations.stationCount - 1) {
        // A zeroed half-width either side is a bridge gap: the carriageway is not stamped there, so its
        // elevation says nothing about the ground and the deck is a voxel structure that answers for it.
        if (road.stations.valueAt(halfWidth, station) <= 0.0) continue
        if (road.stations.valueAt(halfWidth, station + 1) <= 0.0) continue

        val midpoint = (line.arcLengthAt(station) + line.arcLengthAt(station + 1)) * 0.5
        val at = line.pointAt(midpoint)
        val stamped = road.stations.sample(surface, line.stationParamAt(midpoint))
        val offGrade = generated.base.heightAt(at.x, at.y) - stamped

        if (abs(offGrade) > ROAD_OFF_GRADE_TOLERANCE) {
          fail(
            "roads lie on the ground",
            "road ${feature.id} between stations $station and ${station + 1} at " +
                "(${at.x.toInt()}, ${at.y.toInt()}) is ${offGrade.toInt()} m off grade"
          )
          return
        }
      }
    }
  }

  /**
   * No settlement in the sea, and none on a lake.
   *
   * The most embarrassing possible placement bug, and the cheapest to rule out. Named explicitly in the
   * architecture document's list of regression invariants for exactly that reason.
   */
  private fun checkNoSettlementInTheSea(generated: GeneratedWorld, fail: (String, String) -> Unit) {
    val water = generated.world.layers.require<FloatLayer>(LayerId.WATER_LEVEL)
    val metres = water.region.resolution.metresPerCell

    for (feature in generated.world.features.all()) {
      if (feature.kind != FeatureKind.SETTLEMENT) continue
      val site = feature as? PointMarker ?: continue

      val cellX = Math.floor(site.position.x / metres).toInt()
      val cellY = Math.floor(site.position.y / metres).toInt()
      if (!water.region.contains(cellX, cellY)) {
        fail("no settlement in the sea", "${feature.id} at ${site.position} is outside the world")
        return
      }
      if (!water[cellX, cellY].isNaN()) {
        fail("no settlement in the sea", "${feature.id} at ${site.position} stands in water")
        return
      }
    }
  }

  /**
   * Settlements of the same tier respect their minimum separation.
   *
   * Checks the placement rule against its own output. Worth doing because the rule is enforced through a
   * bucket index, and an off-by-one in a bucket search fails silently by letting two cities sit next to each
   * other - which looks plausible enough on a map to survive review.
   */
  private fun checkSettlementsAreSeparated(generated: GeneratedWorld, fail: (String, String) -> Unit) {
    val sites = generated.world.features.all()
      .filter { it.kind == FeatureKind.SETTLEMENT }
      .filterIsInstance<PointMarker>()

    for (i in sites.indices) {
      val tierA = SettlementTier.entries[sites[i].attribute(SettlementChannels.TIER).toInt()]

      for (j in i + 1 until sites.size) {
        val tierB = SettlementTier.entries[sites[j].attribute(SettlementChannels.TIER).toInt()]
        // The rule is one-sided: a settlement clears its own tier's separation from anything its own size or
        // larger, so the constraint between a pair is the smaller tier's - which is the larger distance.
        val required = if (tierA.ordinal >= tierB.ordinal) tierA.separation else tierB.separation
        val actual = sites[i].position.distanceTo(sites[j].position)

        if (actual < required * (1.0 - SEPARATION_TOLERANCE)) {
          fail(
            "settlements are separated",
            "$tierA and $tierB are ${actual.toInt()} m apart, needing ${required.toInt()} m"
          )
          return
        }
      }
    }
  }

  /**
   * Deposits carry a usable type, a positive extent, a richness in range, and an honest tonnage.
   *
   * The tonnage clause is the one worth having. A deposit advertises how much metal is in it, the chunk
   * tier decides voxel by voxel where that metal actually is, and the two agree only because both go
   * through [OreBody]. This is what would notice if one of them stopped.
   */
  private fun checkDepositsAreWellFormed(generated: GeneratedWorld, fail: (String, String) -> Unit) {
    val mean = generated.params.resource.grades.meanYieldKg

    for (feature in generated.world.features.all()) {
      if (feature.kind != FeatureKind.ORE_DEPOSIT) continue
      val deposit = feature as? PointMarker ?: continue

      val type = deposit.attribute(DepositChannels.TYPE).toInt()
      if (type !in ResourceType.entries.indices) {
        fail("deposits are well formed", "${feature.id} has resource type $type")
        return
      }

      val richness = deposit.attribute(DepositChannels.RICHNESS)
      if (richness < 0.0 || richness > 1.0) {
        fail("deposits are well formed", "${feature.id} has richness $richness")
        return
      }

      val radius = deposit.attribute(DepositChannels.RADIUS)
      if (radius <= 0.0) {
        fail("deposits are well formed", "${feature.id} has no extent")
        return
      }

      val tons = deposit.attribute(DepositChannels.TONS)
      if (!(tons > 0.0)) {
        fail("deposits are well formed", "${feature.id} holds $tons tons")
        return
      }

      // The one assertion that keeps the two tiers honest. The world tier picked `radius` so that a body of
      // that size at that concentration holds the advertised tonnage; the chunk tier fills the same shape
      // with the same probability. If those ever drift apart, a deposit claims metal that is not there and
      // nothing else in the system would notice.
      if (MinableOre.of(ResourceType.entries[type]) == null) continue

      val modelled = OreBody.tonsOf(radius, richness, generated.config.voxelSize, mean)
      if (abs(modelled - tons) > tons * TONNAGE_TOLERANCE) {
        fail(
          "deposits are well formed",
          "${feature.id} claims ${tons.toInt()} t but its ${radius.toInt()} m body at richness " +
              "${"%.3f".format(richness)} models ${modelled.toInt()} t"
        )
        return
      }
    }
  }

  /**
   * No two mineable deposits sit on top of each other, and the dispersal rule is only bent where it had to be.
   *
   * Three rules, and they fail differently. The **overlap** rule is the physical one: two intersecting bodies
   * would make one voxel two different ores, and `OreVeins` would settle it by feature order rather than by
   * geology. The **hard separation** rule is `ResourceParams.guaranteeSeparation`, the shortest distance the
   * stage will place two deposits at under any circumstances.
   *
   * The third is the interesting one. `ResourceParams.oreSeparation` is the gameplay rule - every resource
   * samples its own Poisson set, so before `ResourceStage` gained a dispersal pass a copper body and a silver
   * body could land a hundred metres apart, and a player who found one had found both - and it is now a target
   * the guaranteed top-up is **allowed to breach**, because a world that holds every ore is worth more than a
   * world whose deposits are all far apart. What must stay true is that the breach is a last resort rather than
   * the mechanism: the top-up places at most `guaranteedDeposits` of each ore, so at most twice that many
   * deposits in the world can be involved in a close pair. Measured over forty-seven seeds: nothing at all at
   * 192 km, four deposits at worst on a 128 km world, and thirty-three on a 64 km world that has barely room
   * for its own quota. Sixty is the design's bound and none of them came near it.
   *
   * Checked with a bucket grid rather than pairwise, because a full world holds tens of thousands of deposits
   * and the quadratic version of this took long enough to be worth not writing.
   */
  private fun checkOreDepositsAreSpacedApart(generated: GeneratedWorld, fail: (String, String) -> Unit) {
    val target = generated.params.resource.oreSeparation
    val hard = generated.params.resource.guaranteeSeparation
    val clearance = generated.params.resource.bodyClearance

    val deposits = generated.world.features.all()
      .filter { it.kind == FeatureKind.ORE_DEPOSIT }
      .filterIsInstance<PointMarker>()
      .filter { marker ->
        val type = runCatching { marker.attribute(DepositChannels.TYPE).toInt() }.getOrNull() ?: return@filter false
        type in ResourceType.entries.indices && MinableOre.of(ResourceType.entries[type]) != null
      }

    val relaxed = HashSet<FeatureId>()
    val buckets = HashMap<Long, MutableList<PointMarker>>()
    for (deposit in deposits) {
      val cx = Math.floor(deposit.position.x / target).toInt()
      val cy = Math.floor(deposit.position.y / target).toInt()

      for (dy in -1..1) {
        for (dx in -1..1) {
          for (other in buckets[bucketKey(cx + dx, cy + dy)] ?: continue) {
            val distance = deposit.position.distanceTo(other.position)
            if (distance < hard * (1.0 - SEPARATION_TOLERANCE)) {
              fail(
                "ore deposits are spaced apart",
                "${deposit.id} and ${other.id} are ${distance.toInt()} m apart, " +
                    "below the ${hard.toInt()} m even the guarantee will not go under"
              )
              return
            }
            val keptApart = MinableOre.keepApart(typeOf(deposit), typeOf(other))
            if (keptApart && distance < target * (1.0 - SEPARATION_TOLERANCE)) {
              relaxed.add(deposit.id)
              relaxed.add(other.id)
            }

            val bodies = deposit.attribute(DepositChannels.RADIUS) + other.attribute(DepositChannels.RADIUS)
            if (distance < bodies * clearance * (1.0 - SEPARATION_TOLERANCE)) {
              fail(
                "ore deposits are spaced apart",
                "orebodies ${deposit.id} and ${other.id} are ${distance.toInt()} m apart, " +
                    "which their combined ${bodies.toInt()} m of radius overlaps"
              )
              return
            }
          }
        }
      }

      buckets.getOrPut(bucketKey(cx, cy)) { ArrayList() }.add(deposit)
    }

    val allowed = 2 * MinableOre.entries.sumOf { generated.params.resource.ore.floorOf(it) }
    if (relaxed.size > allowed) {
      fail(
        "ore deposits are spaced apart",
        "${relaxed.size} deposits stand closer than the ${target.toInt()} m dispersal target, more than the " +
            "$allowed the guaranteed top-up could account for - the dispersal pass itself is not working"
      )
    }
  }

  /**
   * Every world holds every mineable ore.
   *
   * The promise `MinableOre.guaranteedDeposits` makes, checked against the finished world rather than against
   * the code that is supposed to keep it - which is the whole point of having this file. A world missing an ore
   * is one a player can cross and prove wrong, and it is also the failure that hides best: every other test in
   * the suite passes on such a world by finding nothing and asserting nothing about it.
   *
   * Zero is only a violation for an ore whose floor is above zero. Nothing sets a floor of zero today, and a
   * future ore that legitimately belongs to some worlds and not others should say so there rather than be
   * silently tolerated here.
   */
  private fun checkEveryOreIsInTheWorld(generated: GeneratedWorld, fail: (String, String) -> Unit) {
    val present = HashSet<ResourceType>()
    for (feature in generated.world.features.all()) {
      if (feature.kind != FeatureKind.ORE_DEPOSIT) continue
      val marker = feature as? PointMarker ?: continue
      val type = runCatching { marker.attribute(DepositChannels.TYPE).toInt() }.getOrNull() ?: continue
      if (type in ResourceType.entries.indices) present.add(ResourceType.entries[type])
    }

    for (ore in MinableOre.entries) {
      if (generated.params.resource.ore.floorOf(ore) <= 0) continue
      if (ore.resource in present) continue

      fail(
        "every ore is in the world",
        "not one ${ore.resource.label} deposit anywhere, though every world is promised " +
            "${generated.params.resource.ore.floorOf(ore)}"
      )
      return
    }
  }

  /**
   * The gold placed is the gold [GoldEndowment] promised. The zone mints coin against it, so a world that drifts
   * from the model silently re-sizes its economy.
   *
   * The total may only exceed the model by what the vein floor adds. A world whose rivers carry no gold keeps
   * the placer budget in its lodes, so only the total is held to the model.
   */
  private fun checkGoldHoldsItsEndowment(generated: GeneratedWorld, fail: (String, String) -> Unit) {
    var lodeTons = 0.0
    var placerTons = 0.0
    for (feature in generated.world.features.all()) {
      if (feature.kind != FeatureKind.ORE_DEPOSIT) continue
      val marker = feature as? PointMarker ?: continue
      when (marker.attribute(DepositChannels.TYPE).toInt()) {
        ResourceType.GOLD_LODE.ordinal -> lodeTons += marker.attribute(DepositChannels.TONS)
        ResourceType.GOLD_PLACER.ordinal -> placerTons += marker.attribute(DepositChannels.TONS)
      }
    }

    val area = generated.config.widthMetres * generated.config.heightMetres
    val model = GoldEndowment.tonsIn(area, generated.params.resource)
    val held = lodeTons + placerTons

    if (held < model * (1.0 - GOLD_TOLERANCE) || held > model * GOLD_OVERSHOOT) {
      fail(
        "gold holds its endowment",
        "lodes ${lodeTons.toInt()} t and placers ${placerTons.toInt()} t against a model of ${model.toInt()} t"
      )
    }
  }

  private fun typeOf(deposit: PointMarker): ResourceType {
    return ResourceType.entries[deposit.attribute(DepositChannels.TYPE).toInt()]
  }

  private fun bucketKey(cx: Int, cy: Int) = (cx.toLong() shl 32) xor (cy.toLong() and 0xFFFF_FFFFL)

  /**
   * A fjord's sill stands higher than the basin behind it.
   *
   * The defining property of a fjord, and named in the architecture document's invariant list. It falls out of
   * the overdeepening being proportional to ice flux - the mouth carries less ice than the middle, so it is
   * eroded less - which means if it ever fails, the erosion model has stopped doing the thing it was built to
   * do rather than merely producing an odd number.
   */
  private fun checkFjordSillsAreShallowerThanTheirBasins(
    generated: GeneratedWorld,
    fail: (String, String) -> Unit
  ) {
    for (feature in generated.world.features.all()) {
      if (feature.kind != FeatureKind.FJORD) continue
      val fjord = feature as? PolylineFeature ?: continue

      val floor = runCatching { fjord.stations.channel(Profiles.CHANNEL_FLOOR_ELEVATION) }.getOrNull()
        ?: continue

      val stations = fjord.stations.stationCount
      val mouth = fjord.stations.valueAt(floor, stations - 1)
      var deepest = mouth
      for (station in 0 until stations) {
        deepest = minOf(deepest, fjord.stations.valueAt(floor, station))
      }

      if (mouth < deepest - 1e-6) {
        fail(
          "fjord sills stand above their basins",
          "${feature.id} has its mouth at $mouth, below its deepest basin at $deepest"
        )
        return
      }
    }
  }

  /**
   * No NaN or infinity anywhere it would be meaningless.
   *
   * [LayerId.WATER_LEVEL] is exempt because NaN is its way of saying "no water here", which is a real
   * answer and not a missing one - the alternative, a sentinel elevation, is a number that eventually
   * gets used as a number.
   */
  private fun checkLayersAreFinite(generated: GeneratedWorld, fail: (String, String) -> Unit) {
    for (id in generated.world.layers.ids()) {
      if (id == LayerId.WATER_LEVEL) continue
      val layer = generated.world.layers[id] as? FloatLayer ?: continue

      val bad = layer.data.indexOfFirst { !it.isFinite() }
      if (bad >= 0) {
        fail("finite layers", "$id has ${layer.data[bad]} at index $bad")
      }
    }
  }

  /**
   * The forced ocean margin really is ocean, and nothing was built or routed into it.
   *
   * The margin is what makes the east-west wrap invisible, and it only works if it is *completely* water: one
   * island poking out of it, or one road running into it, and a player at the seam sees the world change under
   * them as they cross. Cheap to assert and impossible to eyeball, since it is the part of the map nobody looks
   * at until they walk off the edge of it.
   */
  private fun checkOceanBorderIsOcean(generated: GeneratedWorld, fail: (String, String) -> Unit) {
    val config = generated.config
    if (config.oceanBorderMetres <= 0.0) return

    val wrap = WorldWrap(config)
    val elevation = generated.world.layers.require<FloatLayer>(LayerId.ELEVATION)
    val metres = elevation.region.resolution.metresPerCell

    for (y in 0 until elevation.region.height) {
      for (x in 0 until elevation.region.width) {
        val worldX = (elevation.region.minX + x + 0.5) * metres
        val worldY = (elevation.region.minY + y + 0.5) * metres
        if (!wrap.isInOceanBorder(worldX, worldY)) continue

        if (elevation[elevation.region.minX + x, elevation.region.minY + y] > config.seaLevel) {
          fail(
            "ocean border",
            "land at (${worldX.toInt()},${worldY.toInt()}), which is inside the ${config.oceanBorderMetres.toInt()} m margin"
          )
          return
        }
      }
    }

    // Settlements are the ones that would actually be noticed, being visible from a long way off.
    for (feature in generated.world.features.all()) {
      if (feature.kind != FeatureKind.SETTLEMENT) continue
      if (wrap.isInOceanBorder(feature.bbox.centerX, feature.bbox.centerY)) {
        fail("ocean border", "a settlement sits in the ocean margin at ${feature.bbox.centerX.toInt()}")
        return
      }
    }
  }

  /**
   * The share of a heightfield that is above sea level.
   *
   * Public and shared, because three callers want this number and each used to compute it: this check, the
   * pipeline test, and - now - the viewer and the sweep, which print it. Two of those copies had already
   * drifted, one of them testing `> 0f` rather than against the world's own sea level.
   *
   * @param layerId [LayerId.BEDROCK_ELEVATION] for what tectonics *aimed* at, [LayerId.ELEVATION] for what
   *   the player gets. They differ by however far erosion and deposition moved the shoreline, and telling
   *   the two apart is the difference between a normalisation bug and a legitimate seed.
   */
  /**
   * Share of the world's **standable land** that is corrupted, or 0 on a world without the layer.
   *
   * Public and beside [landFraction] for the reason that one is: the sweep prints it per seed and the
   * invariant asserts against it, and two measurements of the same quantity would eventually disagree about
   * whether the target is being hit.
   *
   * "Standable" is dry ground clear of lakes - the same denominator `CorruptionStage` solves its threshold
   * over. Measuring against all cells instead would make the reported share swing with the ocean fraction,
   * which is 0.05 to 0.85 across legitimate seeds and has nothing to do with corruption.
   */
  fun corruptedLandShare(generated: GeneratedWorld): Double {
    val corruption = generated.world.layers[LayerId.CORRUPTION] as? FloatLayer ?: return 0.0
    val elevation = generated.world.layers[LayerId.ELEVATION] as? FloatLayer ?: return 0.0
    val waterLevel = generated.world.layers[LayerId.WATER_LEVEL] as? FloatLayer ?: return 0.0
    val seaLevel = generated.config.seaLevel

    var land = 0
    var corrupted = 0
    for (i in corruption.data.indices) {
      if (elevation.data[i] <= seaLevel) continue
      if (!waterLevel.data[i].isNaN()) continue
      land++
      if (corruption.data[i] >= CorruptionStage.CORRUPTED) corrupted++
    }

    return if (land == 0) 0.0 else corrupted.toDouble() / land
  }

  /**
   * The mana's mark on the chronicle: wounds, and the four kinds of event they set off.
   *
   * Five numbers - `wounds, blights, wards, forsaken, seersLost` - printed per seed by the sweep, and it is the
   * *counts* rather than any single check that make this subsystem impossible to ship dead. Each of the four
   * can legitimately be zero on one world (a seed can go a thousand years without a town giving up), and each
   * being zero across a whole sweep is a bug. A per-world assertion can only ever be the weaker of those two.
   *
   * The order is the causal order, which is also the order they can fail in: no wound means no blight, no
   * blight means no ward and nothing forsaken.
   */
  fun manaHistoryCensus(generated: GeneratedWorld): IntArray {
    val chronicle = generated.world.chronicle
    return intArrayOf(
      chronicle.sitesOfKind(SiteKind.WOUND).size,
      chronicle.events.count { it.kind == EventKind.BLIGHT_SPREAD },
      chronicle.events.count { it.kind == EventKind.WARD_RAISED },
      chronicle.events.count { it.kind == EventKind.SETTLEMENT_FORSAKEN },
      chronicle.events.count { it.kind == EventKind.SEER_VANISHED }
    )
  }

  /**
   * Which of [spawnerCensus]' four bands a den's `LEVEL_MAX` falls in.
   *
   * `SpawnerParams.bandOf` is the same grouping expressed in terms of the tunables that decide the edges, and
   * zone-server's `WildSpawnConfig.Band` is the same grouping again. Three copies rather than one because this
   * module is the *measurement* and must not move when a param does - a census that followed its own subject's
   * banding could not see the banding change.
   */
  private fun spawnerBandOf(levelMax: Int): Int = when {
    levelMax <= 8 -> 0
    levelMax <= 40 -> 1
    levelMax <= 79 -> 2
    else -> 3
  }

  /**
   * Spawners per level band: `1..8`, `9..40`, `41..79`, `80..100`.
   *
   * Four numbers rather than a mean, because a mean cannot tell "the whole world is level forty" from "half
   * of it is level one and half is level eighty", and those are a working world and a broken one. The sweep
   * prints this per seed; `checkSpawnersRespectCorruption` asserts the two ends of it.
   */
  fun spawnerCensus(generated: GeneratedWorld): IntArray {
    val bands = IntArray(4)
    for (feature in generated.world.features.all()) {
      if (feature.kind != FeatureKind.BESTIA_SPAWN) continue
      val marker = feature as? PointMarker ?: continue
      bands[spawnerBandOf(marker.attribute(SpawnerChannels.LEVEL_MAX).toInt())]++
    }
    return bands
  }

  /**
   * Dens per square kilometre, over the whole world including its oceans.
   *
   * Beside [spawnerCensus] because the census answers "is the ramp working" and this answers "will a player
   * ever meet anything", which are independent and were confused once already: the shipped world had a
   * perfectly shaped four-band distribution over 656 dens spread across 16 384 km², so a player could walk
   * for kilometres between encounters while every assertion passed.
   *
   * Read it beside [spawnerBandDensity], which is the number `SpawnerParams` is actually set in. This one is
   * a whole-world average and so is dominated by how much ocean a seed happens to have.
   */
  fun spawnerDensity(generated: GeneratedWorld): Double {
    val dens = generated.world.features.all().count { it.kind == FeatureKind.BESTIA_SPAWN }
    val config = generated.config
    val squareKm = (config.widthCells * config.heightCells) *
        (config.baseResolution.metresPerCell / 1_000.0).let { it * it }
    return if (squareKm <= 0.0) 0.0 else dens / squareKm
  }

  /**
   * Creatures per square kilometre in each of [spawnerCensus]' four bands.
   *
   * **The measurement `SpawnerParams.starterDensity` and its siblings are set against, and the only one that
   * can see them missed.** The budget is stated per band in this unit, and a kilometre cell that could not
   * reach its target - too few candidates on the ground, or `packCeiling` biting on the absorption - shows up
   * here as a band below the number it was given, and nowhere else. `spawnerDensity` cannot see it because it
   * averages the bands together, and `spawnerCensus` cannot because it counts dens rather than creatures.
   *
   * Normalised per band by the kilometre cells that band actually occupies, not by the world: the bands cover
   * wildly different amounts of country - the starter ring is a few hundred square kilometres against an
   * endgame of thousands - so dividing each by the whole world would say nothing about any of them. Cells are
   * counted from the markers themselves, so ground no den stands on is correctly not counted as empty.
   */
  fun spawnerBandDensity(generated: GeneratedWorld): DoubleArray {
    val creatures = DoubleArray(4)
    val cells = Array(4) { HashSet<Long>() }
    val metres = generated.config.baseResolution.metresPerCell

    for (feature in generated.world.features.all()) {
      if (feature.kind != FeatureKind.BESTIA_SPAWN) continue
      val marker = feature as? PointMarker ?: continue
      val band = spawnerBandOf(marker.attribute(SpawnerChannels.LEVEL_MAX).toInt())

      creatures[band] += marker.attribute(SpawnerChannels.PACK)
      val cellX = floor(marker.position.x / metres).toLong()
      val cellY = floor(marker.position.y / metres).toLong()
      cells[band].add((cellX shl 32) or (cellY and 0xFFFFFFFFL))
    }

    val squareKmPerCell = (metres / 1_000.0) * (metres / 1_000.0)
    return DoubleArray(4) { band ->
      val occupied = cells[band].size * squareKmPerCell
      if (occupied <= 0.0) 0.0 else creatures[band] / occupied
    }
  }

  fun landFraction(generated: GeneratedWorld, layerId: LayerId = LayerId.ELEVATION): Double {
    val elevation = generated.world.layers.require<FloatLayer>(layerId)
    val seaLevel = generated.config.seaLevel
    return elevation.data.count { it > seaLevel }.toDouble() / elevation.data.size
  }

  /**
   * The mean of a raster over dry land only, or 0 on a world with no land.
   *
   * Over land rather than over everything, because the layers this is asked of are properties of ground -
   * canopy cover being the first - and averaging in the ocean answers a different question badly: a forested
   * world with a lot of sea would report a fifth of its real cover, and the figure would move when the land
   * fraction moved rather than when the thing being measured did.
   *
   * Public and shared for the reason [landFraction] is: the viewer and the sweep both print it.
   */
  fun meanOverLand(generated: GeneratedWorld, layerId: LayerId): Double {
    val layer = generated.world.layers[layerId] as? FloatLayer ?: return 0.0
    val elevation = generated.world.layers[LayerId.ELEVATION] as? FloatLayer ?: return 0.0
    val seaLevel = generated.config.seaLevel

    var sum = 0.0
    var land = 0
    for (i in layer.data.indices) {
      if (elevation.data[i] <= seaLevel) continue
      sum += layer.data[i]
      land++
    }

    return if (land == 0) 0.0 else sum / land
  }

  /**
   * The share of dry land classified as any of [kinds].
   *
   * Public and shared for [meanOverLand]'s reason: the sweep prints it and
   * [checkVolcanicBiomesStandOnVolcanoes] bounds it, and a figure two readers measure differently is one neither
   * can be trusted about.
   */
  fun landShareOfBiomes(generated: GeneratedWorld, vararg kinds: Biome): Double {
    val biome = generated.world.layers[LayerId.BIOME] as? IntLayer ?: return 0.0
    val elevation = generated.world.layers[LayerId.ELEVATION] as? FloatLayer ?: return 0.0
    val seaLevel = generated.config.seaLevel

    val wanted = kinds.toSet()
    var matched = 0
    var land = 0
    for (i in biome.data.indices) {
      if (elevation.data[i] <= seaLevel) continue
      land++
      if (Biome.entries[biome.data[i]] in wanted) matched++
    }

    return if (land == 0) 0.0 else matched.toDouble() / land
  }

  /**
   * The share of dry land within [metres] of any of [points].
   *
   * A **reach** rather than a count, and the difference is the whole reason this exists. "The world has forty
   * cave systems" is a fact about the map; "one land cell in twenty is within an hour's walk of a way in" is a
   * fact about what a player experiences, and those two come apart completely when the things being counted
   * cluster - which caves do, because they follow the limestone.
   *
   * Public and shared for the reason [landFraction] is: the sweep and the viewer both print it, and a figure
   * two tools measure differently is one neither can be trusted about.
   *
   * Measured on the coarse grid, so at a kilometre a cell it is exact to about that. That is the right
   * precision for a question posed in kilometres, and a metre-accurate answer would cost a distance transform
   * over sixteen million cells to say the same thing.
   */
  fun landShareNear(
    generated: GeneratedWorld,
    elevation: FloatLayer,
    points: List<Vec2d>,
    metres: Double
  ): Double {
    if (points.isEmpty()) return 0.0

    val config = generated.config
    val cell = config.baseResolution.metresPerCell
    val seaLevel = config.seaLevel
    val radius = metres * metres

    // Bucketed by a grid of the search radius, so each land cell tests the points in the nine buckets around
    // it rather than all of them. A world with a few thousand entrances and sixteen million cells is otherwise
    // a hundred billion distance tests.
    val bucket = HashMap<Long, MutableList<Vec2d>>()
    for (point in points) {
      val key = bucketKey(point.x, point.y, metres)
      bucket.getOrPut(key) { ArrayList() }.add(point)
    }

    var land = 0
    var near = 0
    for (cellY in 0 until config.heightCells) {
      for (cellX in 0 until config.widthCells) {
        val x = (cellX + 0.5) * cell
        val y = (cellY + 0.5) * cell
        if (elevation.sampleBilinear(x, y) <= seaLevel) continue
        land++

        val bx = Math.floorDiv(x.toLong(), metres.toLong())
        val by = Math.floorDiv(y.toLong(), metres.toLong())
        var found = false
        for (dy in -1..1) {
          for (dx in -1..1) {
            val list = bucket[(bx + dx) * BUCKET_STRIDE + (by + dy)] ?: continue
            for (point in list) {
              val ex = point.x - x
              val ey = point.y - y
              if (ex * ex + ey * ey <= radius) {
                found = true
                break
              }
            }
            if (found) break
          }
          if (found) break
        }
        if (found) near++
      }
    }

    return if (land == 0) 0.0 else near.toDouble() / land
  }

  private fun bucketKey(x: Double, y: Double, metres: Double): Long =
    Math.floorDiv(x.toLong(), metres.toLong()) * BUCKET_STRIDE + Math.floorDiv(y.toLong(), metres.toLong())

  /** Wide enough that a world 2 000 buckets across cannot alias one row onto the next. */
  private const val BUCKET_STRIDE = 1_000_003L

  /**
   * How many distinct lake basins the world holds.
   *
   * Public for the same reason [landFraction] is: the sweep and the viewer both print it, and a number two
   * tools measure differently is a number neither can be trusted about. Counts distinct `LAKE_ID` values
   * rather than cells, because "one lake the size of a sea" and "forty tarns" cover the same area and are not
   * the same world.
   */
  fun lakeCount(generated: GeneratedWorld): Int {
    val lakes = generated.world.layers[LayerId.LAKE_ID] as? IntLayer ?: return 0

    val ids = HashSet<Int>()
    for (id in lakes.data) {
      if (id != 0) ids.add(id)
    }
    return ids.size
  }

  private fun checkLandFraction(generated: GeneratedWorld, fail: (String, String) -> Unit) {
    val land = landFraction(generated)

    // Loose bounds on purpose. Tectonics normalises the *bedrock* land fraction exactly; erosion and
    // deposition then move the shoreline, and how far they move it is a legitimate property of the seed.
    // What this catches is a world that came out entirely ocean or entirely land, which is unusable.
    if (land < 0.05 || land > 0.85) {
      fail("land fraction", "${"%.3f".format(Locale.ROOT, land)} of the world is above sea level")
    }
  }

  /**
   * Discharge never decreases downstream.
   *
   * The invariant the architecture document names explicitly, and the one that catches almost any error
   * in flow routing or accumulation. Water joins a river; it does not leave one.
   */
  private fun checkDischargeGrowsDownstream(
    generated: GeneratedWorld,
    fail: (String, String) -> Unit
  ) {
    val discharge = generated.world.layers.require<FloatLayer>(LayerId.DISCHARGE)
    val direction = generated.world.layers.require<IntLayer>(LayerId.FLOW_DIRECTION)
    val region = discharge.region

    var worst = 0.0
    var worstAt = ""

    for (y in region.minY..region.maxY) {
      for (x in region.minX..region.maxX) {
        val d = direction[x, y]
        if (d == D8.NONE) continue

        val here = discharge[x, y].toDouble()
        val downstream = discharge[x + D8.DX[d], y + D8.DY[d]].toDouble()
        // A relative tolerance: these are floats accumulated over thousands of cells, so exact
        // monotonicity is not available and demanding it would only produce noise.
        val drop = here - downstream
        if (drop > worst && drop > here * 1e-4) {
          worst = drop
          worstAt = "($x,$y) $here -> $downstream"
        }
      }
    }

    if (worstAt.isNotEmpty()) {
      fail("discharge grows downstream", "worst drop $worst at $worstAt")
    }
  }

  /** A cell has a water biome exactly when it has a water level, and never otherwise. */
  private fun checkWaterIsWhereTheBiomeSaysItIs(
    generated: GeneratedWorld,
    fail: (String, String) -> Unit
  ) {
    val biome = generated.world.layers.require<IntLayer>(LayerId.BIOME)
    val water = generated.world.layers.require<FloatLayer>(LayerId.WATER_LEVEL)
    val region = biome.region

    var mismatches = 0
    var example = ""

    for (y in region.minY..region.maxY) {
      for (x in region.minX..region.maxX) {
        val isWaterBiome = Biome.entries[biome[x, y]].isWater
        val hasWater = !water[x, y].isNaN()
        if (isWaterBiome != hasWater) {
          mismatches++
          if (example.isEmpty()) {
            example = "($x,$y) biome=${Biome.entries[biome[x, y]]} waterLevel=${water[x, y]}"
          }
        }
      }
    }

    if (mismatches > 0) {
      fail("water biome matches water level", "$mismatches cells disagree, e.g. $example")
    }
  }

  /**
   * Every volcanic cell is within an edifice of an actual vent, and there are not too many of them.
   *
   * The structural half is the one that cannot be satisfied by accident. `VOLCANIC_FIELD` and `GEOTHERMAL_BASIN`
   * are placed from a distance transform over the vent markers, so a cell carrying one and standing fifty
   * kilometres from the nearest vent would mean the transform, the marker set or the biome ordinals had come
   * apart - and none of those failures is visible on a map, because a patch of volcanic ground in the wrong
   * province looks exactly like a patch of volcanic ground in the right one.
   *
   * ### The share is bounded against the world's own size, not against a flat number
   *
   * `BiomeParams.volcanicVentRange` is a raw 5 km because an edifice is 10-30 km across on any world, while
   * `VolcanismParams.arcVentSpacing` *is* scaled - so every world gets about two dozen vents and the share they
   * cover falls quadratically with the world's edge. A flat bound would either pass vacuously at genesis scale or
   * fail on every test world. So the bound is expressed as "no more than this many vents' worth of edifice",
   * which is the quantity that is actually invariant, and it catches the failure that matters: a range that
   * scaled by mistake, or a rung that matched everything.
   */
  private fun checkVolcanicBiomesStandOnVolcanoes(
    generated: GeneratedWorld,
    fail: (String, String) -> Unit
  ) {
    val biome = generated.world.layers.require<IntLayer>(LayerId.BIOME)
    val region = biome.region
    val metres = region.resolution.metresPerCell

    val vents = generated.world.features.all()
      .filter { it.kind == FeatureKind.VOLCANIC_VENT }
      .filterIsInstance<PointMarker>()
      .map { it.position }

    // The range the stage was actually built with, not a copy of the default - a params file that widened it
    // would otherwise fail here for having been obeyed.
    val range = generated.params.biome.volcanicVentRange

    var volcanic = 0
    var stranded = 0
    var example = ""

    for (y in region.minY..region.maxY) {
      for (x in region.minX..region.maxX) {
        val kind = Biome.entries[biome[x, y]]
        if (kind != Biome.VOLCANIC_FIELD && kind != Biome.GEOTHERMAL_BASIN) continue
        volcanic++

        // Cell centre against the nearest vent. One cell of slack because the placement measures cell-centre to
        // *cell containing a vent*, so a cell on the rim can be up to a diagonal further from the vent itself.
        val cx = (x + 0.5) * metres
        val cy = (y + 0.5) * metres
        val nearest = vents.minOfOrNull { hypot(it.x - cx, it.y - cy) } ?: Double.MAX_VALUE

        if (nearest > range + metres * 1.5) {
          stranded++
          if (example.isEmpty()) {
            example = "($x,$y) is $kind but the nearest of ${vents.size} vents is ${nearest.toInt()} m away"
          }
        }
      }
    }

    if (stranded > 0) {
      fail("volcanic biomes stand on volcanoes", "$stranded stranded cells, e.g. $example")
    }

    if (vents.isEmpty()) {
      // A world with no convergent boundary and no hotspot on land is legitimate, and then there must be no
      // volcanic ground at all. Stated rather than skipped, because "no vents" is also what a broken vent
      // emitter looks like and this is the one place the pair can be checked against each other.
      if (volcanic > 0) fail("volcanic biomes need a vent", "$volcanic volcanic cells and no vents at all")
      return
    }

    // Area of one edifice in cells, times a generous allowance for vents whose discs overlap being counted once
    // and for the transform's cell quantisation rounding outward.
    val perVent = Math.PI * (range / metres) * (range / metres)
    val bound = vents.size * perVent * VOLCANIC_AREA_SLACK

    if (volcanic > bound) {
      fail(
        "volcanic ground fits its vents",
        "$volcanic volcanic cells against ${bound.toInt()} for ${vents.size} vents at ${range.toInt()} m"
      )
    }
  }

  /**
   * The world has standing fresh water somewhere on it.
   *
   * The check whose absence hid the longest-lived defect in this module. `hydro/Lakes.kt` was written complete,
   * with an endorheic evaporation balance and unit tests over synthetic pits, and **never once received a
   * basin**: erosion conditions its output surface to be depression-free, nothing else dug one, so `LAKE_ID`
   * was zero on every world at every size. [checkLakesStandAboveTheirBeds] skipped every cell of it and
   * reported success, which is how an invariant the architecture document listed as asserted was in fact
   * asserting nothing.
   *
   * So this is deliberately the one lake property stated *unconditionally*. It can be, because both sources of
   * standing water are now guaranteed rather than incidental: glacial overdeepening delivers where ice ran, and
   * `geo/ClosedBasins` puts a tectonic basin on every continent whether it froze or not - by construction, not
   * by tuning. See the note there on why the depression cannot fail to be one.
   */
  private fun checkTheWorldHasStandingWater(
    generated: GeneratedWorld,
    fail: (String, String) -> Unit
  ) {
    val lakes = generated.world.layers.require<IntLayer>(LayerId.LAKE_ID)
    if (lakes.data.any { it != 0 }) return

    val basins = generated.world.features.all().count { it.kind == FeatureKind.TECTONIC_BASIN }
    fail(
      "the world has standing water",
      "no cell belongs to a lake, on a world with $basins closed basins carved into it"
    )
  }

  /** A lake surface must be above the ground it covers. Trivially true, catastrophic when false. */
  private fun checkLakesStandAboveTheirBeds(
    generated: GeneratedWorld,
    fail: (String, String) -> Unit
  ) {
    val water = generated.world.layers.require<FloatLayer>(LayerId.WATER_LEVEL)
    val elevation = generated.world.layers.require<FloatLayer>(LayerId.ELEVATION)
    val lakes = generated.world.layers.require<IntLayer>(LayerId.LAKE_ID)
    val region = water.region

    for (y in region.minY..region.maxY) {
      for (x in region.minX..region.maxX) {
        if (lakes[x, y] == 0) continue
        val level = water[x, y]
        if (level.isNaN() || level < elevation[x, y]) {
          fail(
            "lake stands above its bed",
            "($x,$y) lake ${lakes[x, y]} surface $level, bed ${elevation[x, y]}"
          )
          return
        }
      }
    }
  }

  /**
   * Every closed basin is a dry-land depression of a plausible size.
   *
   * The floor is the one that matters. A basin carved below sea level is not an inland sea - `FlowRouting` calls
   * anything under the waterline ocean and `Lakes` skips ocean cells, so what it actually produces is a pocket
   * of sea in the middle of a continent with no coast to it and no lake in it. `ClosedBasinParams.freeboard`
   * exists to prevent that, and this is what keeps it honest when the depths are next retuned.
   *
   * The radius bound is the same class of tripwire as the cirque and trough caps: unbounded growth in a
   * landform's size is how this module has produced 12 km cirques and 93 km valley floors, and both times the
   * cause was a formula with nothing on the far side of it.
   */
  private fun checkClosedBasinsCanHoldWater(
    generated: GeneratedWorld,
    fail: (String, String) -> Unit
  ) {
    val seaLevel = generated.config.seaLevel
    val widest =
      minOf(generated.config.widthMetres, generated.config.heightMetres) * MAX_BASIN_WORLD_SHARE

    for (feature in generated.world.features.all()) {
      if (feature.kind != FeatureKind.TECTONIC_BASIN) continue
      val marker = feature as? PointMarker ?: continue

      val floor = runCatching { marker.attribute(ClosedBasins.CHANNEL_FLOOR) }.getOrNull() ?: continue
      val radius = marker.attribute(ClosedBasins.CHANNEL_RADIUS)
      val depth = marker.attribute(ClosedBasins.CHANNEL_DEPTH)

      if (floor <= seaLevel) {
        fail(
          "closed basins can hold water",
          "basin ${feature.id} has its floor at ${floor.toInt()} m, at or below sea level"
        )
        return
      }
      if (depth <= 0.0 || radius <= 0.0 || radius > widest) {
        fail(
          "closed basins can hold water",
          "basin ${feature.id} is ${radius.toInt()} m across and ${depth.toInt()} m deep"
        )
        return
      }
    }
  }

  /** The layers documented as normalised really are. Catches a scaling change nobody propagated. */
  private fun checkNormalisedLayersAreInRange(
    generated: GeneratedWorld,
    fail: (String, String) -> Unit
  ) {
    val unitRange = listOf(
      LayerId.ROCK_HARDNESS, LayerId.CRUST_AGE, LayerId.SOIL_FERTILITY,
      LayerId.BIOME_CONFIDENCE, LayerId.PRECIPITATION_SEASONALITY, LayerId.CANOPY_COVER,
      LayerId.MANA_POTENTIAL
    )

    for (id in unitRange) {
      val layer = generated.world.layers[id] as? FloatLayer ?: continue
      val low = layer.data.min()
      val high = layer.data.max()
      if (low < -1e-4 || high > 1.0 + 1e-4) {
        fail("normalised layers in range", "$id spans $low..$high")
      }
    }

    val precipitation = generated.world.layers.require<FloatLayer>(LayerId.PRECIPITATION)
    if (precipitation.data.min() < -1e-4) {
      fail("normalised layers in range", "precipitation goes negative")
    }

    for (id in SeasonalPrecipitation.LAYERS) {
      val season = generated.world.layers[id] as? FloatLayer ?: continue
      if (season.data.min() < -1e-4) {
        fail("normalised layers in range", "$id goes negative")
      }
    }
  }

  /**
   * The four seasonal precipitation layers sum to [LayerId.PRECIPITATION].
   *
   * The layers' entire claim, and a claim that is easy to break from a distance: the annual field is calibrated
   * to a configured mean after the seasonal fields are summed out of it, so any scaling applied to one and not
   * the other leaves four layers that describe a different year from the one every existing consumer reads.
   * The first implementation did exactly that.
   *
   * Registered as a sweep invariant rather than left to the unit test because it is a property of every world
   * and costs one pass over five layers. A unit test on one seed would not catch a scale factor that only
   * misbehaves where the annual mean comes out near zero.
   */
  private fun checkSeasonalPrecipitationSumsToTheAnnualField(
    generated: GeneratedWorld,
    fail: (String, String) -> Unit
  ) {
    val annual = generated.world.layers[LayerId.PRECIPITATION] as? FloatLayer ?: return
    val seasons = SeasonalPrecipitation.LAYERS.map {
      generated.world.layers[it] as? FloatLayer ?: return
    }

    for (i in annual.data.indices) {
      var sum = 0.0
      for (season in seasons) sum += season.data[i].toDouble()

      // Absolute, in millimetres, because the annual field spans four orders of magnitude across a world and a
      // relative tolerance would be meaningless in a desert. Half a millimetre is float precision on a sum of
      // four values of a few hundred; the bug this catches is off by hundreds.
      if (abs(sum - annual.data[i]) > SEASONAL_SUM_TOLERANCE) {
        fail(
          "seasonal precipitation sums to the annual field",
          "cell $i has seasons summing to $sum against an annual ${annual.data[i]}"
        )
        return
      }
    }
  }

  /**
   * Every river reach's bed descends from head to mouth.
   *
   * A river that flows uphill is the classic worldgen bug, and the one most likely to survive visual
   * inspection - at map scale a channel looks the same whichever way the water is going.
   */
  /**
   * Rivers that reach the sea open out into a mouth, and not all by the same amount.
   *
   * Two claims over the world's sea mouths, and both are tripwires rather than physics. The first is habit 6:
   * the flare is drawn per reach inside `HydrologyStage`, and a wiring slip there - the mouth measured from the
   * wrong end, the flare applied to the shoulder only - would leave every river exactly as wide at the sea as
   * two kilometres up, with every test green. The second is the reason the flare is drawn per reach at all:
   * mouths that all came out alike would read as a stamp.
   *
   * Only with enough sea mouths to say anything: four can come out alike by chance, and on seed 2 they do.
   */
  private fun checkRiversWidenToTheirMouths(generated: GeneratedWorld, fail: (String, String) -> Unit) {
    val seaLevel = generated.config.seaLevel
    val flares = ArrayList<Double>()

    for (feature in generated.world.features.all()) {
      if (feature.kind != FeatureKind.RIVER_CHANNEL) continue
      val river = feature as? PolylineFeature ?: continue
      val line = river.centerline
      if (line.length <= MOUTH_FLARE_REFERENCE) continue

      val water = river.stations.channel(Profiles.CHANNEL_WATER_ELEVATION)
      if (river.stations.sample(water, line.stationParamAt(line.length)) > seaLevel + MOUTH_SEA_TOLERANCE) continue

      val width = river.stations.channel(Profiles.CHANNEL_WIDTH)
      val atMouth = river.stations.sample(width, line.stationParamAt(line.length))
      val upstream = river.stations.sample(width, line.stationParamAt(line.length - MOUTH_FLARE_REFERENCE))
      if (upstream > 0.0) flares.add(atMouth / upstream)
    }

    if (flares.size < MIN_SEA_MOUTHS) return
    flares.sort()

    val median = flares[flares.size / 2]
    if (median < MIN_MEDIAN_MOUTH_FLARE) {
      fail(
        "rivers widen to their mouths",
        "median sea mouth is ${"%.2f".format(median)}x its width ${MOUTH_FLARE_REFERENCE.toInt()} m upstream " +
            "over ${flares.size} mouths; expected at least $MIN_MEDIAN_MOUTH_FLARE"
      )
    }
    if (flares.last() < flares.first() * MIN_MOUTH_FLARE_SPREAD) {
      fail(
        "rivers widen to their mouths",
        "every sea mouth flares alike: ${"%.2f".format(flares.first())}..${"%.2f".format(flares.last())} " +
            "over ${flares.size} mouths"
      )
    }
  }

  /**
   * No hill stands on anything built, worked or wet.
   *
   * `KnollStage` keeps every hill's foot clear of these when it places it, and this re-asks the question of the
   * finished world by a different route - per hill, against the feature index, by plain geometry - so a keep-out
   * that silently stopped matching (a renamed kind, a feature class that changed) shows up as a hill standing
   * in a field rather than as nothing at all. A hill on a building lifts the ground through the floor; one on a
   * river bank walls the water in; one on a street humps the paving.
   *
   * Roads are deliberately absent: a hill may straddle one, lowered so the road's own profile cuts it, and that
   * is the design rather than a defect.
   */
  private fun checkKnollsStandClearOfWhatIsBuilt(generated: GeneratedWorld, fail: (String, String) -> Unit) {
    for (feature in generated.world.features.all()) {
      if (feature.kind != FeatureKind.KNOLL) continue
      val hill = feature as? PointFeature ?: continue
      val box = hill.bbox
      for (other in generated.world.features.query(box)) {
        val clash = when (other.kind) {
          FeatureKind.RIVER_CHANNEL, FeatureKind.STREET -> {
            val line = (other as? PolylineFeature)?.centerline ?: continue
            line.project(hill.center).distance < hill.radius + other.corridorWidthMax - KNOLL_TOLERANCE
          }
          FeatureKind.LAKE, FeatureKind.OXBOW_LAKE, FeatureKind.FIELD -> {
            val area = other as? AreaFeature ?: continue
            area.contains(hill.center.x, hill.center.y) ||
                area.ring.project(hill.center).distance < hill.radius - KNOLL_TOLERANCE
          }
          FeatureKind.SETTLEMENT_GRADING -> {
            val disc = other as? PointFeature ?: continue
            disc.center.distanceTo(hill.center) < disc.radius + hill.radius - KNOLL_TOLERANCE
          }
          FeatureKind.BUILDING -> {
            val building = other as? net.bestia.worldgen.vector.FootprintFeature ?: continue
            building.center.distanceTo(hill.center) < hill.radius + building.halfLength - KNOLL_TOLERANCE
          }
          FeatureKind.BRIDGE -> {
            val bridge = other as? PointMarker ?: continue
            bridge.position.distanceTo(hill.center) < hill.radius - KNOLL_TOLERANCE
          }
          else -> false
        }
        if (clash) {
          fail(
            "knolls stand clear of what is built",
            "${hill.id} (r ${"%.0f".format(hill.radius)} m at ${hill.center}) overlaps ${other.kind} ${other.id}"
          )
          return
        }
      }
    }
  }

  private fun checkRiverBedsDescend(generated: GeneratedWorld, fail: (String, String) -> Unit) {
    for (feature in generated.world.features.all()) {
      if (feature.kind != FeatureKind.RIVER_CHANNEL) continue
      val river = feature as? PolylineFeature ?: continue

      val bed = river.stations.channel(Profiles.CHANNEL_BED_ELEVATION)
      var previous = Double.MAX_VALUE

      for (station in 0 until river.stations.stationCount) {
        val here = river.stations.valueAt(bed, station)
        if (here > previous + BED_TOLERANCE) {
          fail(
            "river beds descend",
            "${feature.id} rises from $previous to $here at station $station"
          )
          return
        }
        previous = here
      }
    }
  }

  /**
   * A feature's bounding box really does contain its geometry.
   *
   * The spatial index is built from these boxes, so an underestimate means chunk generation silently
   * misses a feature that should have influenced it - and the symptom is a river that stops at an
   * invisible line, which reads exactly like a chunk seam and sends you looking in the wrong place.
   */
  private fun checkFeatureBoundsContainTheirGeometry(
    generated: GeneratedWorld,
    fail: (String, String) -> Unit
  ) {
    for (feature in generated.world.features.all()) {
      for (line in feature.outline()) {
        for (point in line.points) {
          if (!feature.bbox.contains(point.x, point.y)) {
            fail("feature bounds contain geometry", "${feature.id} ${feature.kind} misses $point")
            return
          }
        }
      }
    }
  }

  /** Metres a bed may rise between stations before it counts as flowing uphill. */
  private const val BED_TOLERANCE = 1e-6

  /**
   * Millimetres by which the four seasonal fields may differ from their annual sum.
   *
   * Float layers holding a sum of four values of a few hundred millimetres, so this is precision rather than
   * tolerance for error. The defect it exists to catch - a calibration factor applied to the annual field and
   * not to its parts - is off by hundreds of millimetres, not by half of one.
   */
  private const val SEASONAL_SUM_TOLERANCE = 0.5

  /**
   * Metres a mine may sit from the deposit it works.
   *
   * A mine is placed *at* its deposit, so the honest tolerance is zero - one coarse cell of slack is here only
   * because the position travels through a bilinear-sampled candidate and back, not because a mine is allowed to
   * wander. If this ever needs raising, the placement has drifted.
   */
  private const val MINE_DEPOSIT_TOLERANCE = 1_200.0

  /** Metres from open water a lighthouse may stand. Its own placement gate is tighter; this is the tripwire. */
  private const val LIGHTHOUSE_COAST_TOLERANCE = 2_000.0

  /** Metres a lighthouse or a monastery must keep from any settlement, which is what makes it not part of one. */
  private const val BUILT_SITE_CLEARANCE = 3_000.0

  /**
   * Largest a closed basin may be, as a share of the world's short edge.
   *
   * A lake a tenth of a continent across is Baikal, and generous. The bound is here at all because two
   * landforms in this pipeline have already run away - a cirque reached 12 km radius and a trough floor 93 km
   * of half-width - and in both cases the formula was a cube root with nothing on the far side of it.
   */
  private const val MAX_BASIN_WORLD_SHARE = 0.1

  /**
   * Slack on the separation check.
   *
   * Settlements are placed at cell centres, so two of them can legitimately sit a fraction of a cell closer
   * than the nominal separation. Demanding it exactly would fail on the grid rather than on the rule.
   */
  private const val SEPARATION_TOLERANCE = 0.02

  /**
   * How far a deposit's advertised tonnage may sit from what its geometry models, as a fraction.
   *
   * Small because the two are the same closed form evaluated twice - anything beyond rounding means one
   * side changed and the other did not.
   */
  private const val TONNAGE_TOLERANCE = 0.001

  /** Rounding room under the gold model; nothing in the stage places less gold than it was asked to. */
  private const val GOLD_TOLERANCE = 0.02

  /** Most the vein floor may lift the gold total above the model. Measured at most 1.02 on 128 and 512 km worlds. */
  private const val GOLD_OVERSHOOT = 1.05

  /** People a settlement's sector counts may miss by, from truncating seven shares. */
  private const val EMPLOYMENT_TOLERANCE = 8

  /**
   * How far over the sum of its vents' disc areas the volcanic ground may come.
   *
   * Generous, and it has to be. The bound counts each vent's edifice separately while overlapping discs are one
   * patch of ground, the distance transform quantises to whole cells and therefore rounds outward, and the
   * `GEOTHERMAL_BASIN` rung's wetness gate cuts the annulus by an amount that varies with the terrain. So this
   * catches a range that scaled by mistake or a rung matching everything - an order-of-magnitude failure - and
   * deliberately not a tuning drift, which is what the measurements in `BiomeParams` are for.
   */
  private const val VOLCANIC_AREA_SLACK = 1.6

  /**
   * The site kinds an abandoned settlement can leave behind.
   *
   * One per cause that leaves something walkable: a razed or emptied town leaves a `RUIN`, an eruption leaves an
   * `ASH_RUIN`. Stated as a list rather than derived, because `SiteKind` also holds six kinds that are *built* and
   * one that is a landform, and "every residue names a ruined settlement" is false of all of those.
   */
  private val RESIDUE_KINDS = listOf(SiteKind.RUIN, SiteKind.ASH_RUIN)

  /** Metres a roadside inn may sit from the centreline of the road it serves. */
  private const val INN_ROAD_TOLERANCE = 50.0

  /**
   * Metres an inn must keep from any settlement.
   *
   * Slack against `EconomyParams.innClearance`, which is measured against *founded* settlements only - a site
   * history never settled is not a town and an inn beside it is correct.
   */
  private const val INN_SETTLEMENT_CLEARANCE = 500.0

  /**
   * Metres a coastline station may stand from sea level before the trace is judged to be on the wrong surface.
   *
   * Loose enough for the sub-cell interpolation and the resampling to move a vertex, tight enough that a trace
   * run against the kilometre raster cannot pass: on the coastal shelf's own gradient of about a hundredth,
   * two metres of vertical error is two hundred metres of horizontal error.
   */
  private const val WATERLINE_TOLERANCE = 2.0

  /** How far around a segment to gather the features that shaped the ground under it. */
  private const val WATERLINE_PROBE = 500.0

  /**
   * How many stations may stand off the waterline before the trace is judged to be on the wrong surface.
   *
   * Two percent. A trace against the kilometre raster would put nearly all of them out, so anything short of a
   * large share is not that failure - and the steep ground that produces the legitimate outliers is a small
   * fraction of any world's shore.
   */
  private const val WATERLINE_STRAY_SHARE = 0.02

  /**
   * The corrupted share of the land is the share the designer asked for.
   *
   * The claim `CorruptionStage`'s quantile solve makes, and the only thing that can falsify it. A fixed
   * threshold would fail this on most seeds, which is why there is not one; a solve that took its quantile
   * over the wrong denominator - every cell rather than the land - would fail it on every seed with an
   * unusual ocean share, which is the mistake worth catching here.
   *
   * Never vacuous: every world this pipeline produces has land, floored at 5% by `checkLandFraction`.
   */
  private fun checkCorruptionHitsItsTarget(
    generated: GeneratedWorld,
    fail: (String, String) -> Unit
  ) {
    if (generated.world.layers[LayerId.CORRUPTION] == null) return

    val target = generated.params.corruption.corruptedLandShare
    val actual = corruptedLandShare(generated)

    if (abs(actual - target) > CORRUPTED_SHARE_TOLERANCE) {
      fail(
        "corrupted land share is on target",
        "%.3f of the land is corrupted, asked for %.3f".format(actual, target)
      )
    }
  }

  /**
   * Standing settlements hold the corruption back.
   *
   * Falsifies "suppression is computed and then multiplied by something that is one everywhere", which is
   * exactly the shape a shipped-dead subsystem takes here: the corrupted share would still hit its target,
   * the map would still look plausible, and towns would sit in blight.
   *
   * Deliberately **not** "no corruption near a town". That would be false at the fringe of a province that
   * reaches a village, and forbidding it would rule out the corrupted-cellar-under-a-city hook that
   * `CorruptionParams.suppressionStrength` is deliberately below one to allow. What is asserted is that the
   * near-town mean is well under the land mean - a ratio, so it does not move when the target does.
   */
  private fun checkCorruptionAvoidsCivilisation(
    generated: GeneratedWorld,
    fail: (String, String) -> Unit
  ) {
    val corruption = generated.world.layers[LayerId.CORRUPTION] as? FloatLayer ?: return
    val civDistance = generated.world.layers[LayerId.CIVILISATION_DISTANCE] as? FloatLayer ?: return
    val elevation = generated.world.layers[LayerId.ELEVATION] as? FloatLayer ?: return
    val seaLevel = generated.config.seaLevel
    val near = generated.params.corruption.suppressionRange / 3.0

    var nearSum = 0.0
    var nearCount = 0
    var landSum = 0.0
    var landCount = 0

    for (i in corruption.data.indices) {
      if (elevation.data[i] <= seaLevel) continue
      landSum += corruption.data[i]
      landCount++
      if (civDistance.data[i] <= near) {
        nearSum += corruption.data[i]
        nearCount++
      }
    }

    // A world history emptied entirely has no standing settlement and therefore no near-town cells. That is
    // a legitimate seed and there is nothing to assert about it - but say so out loud rather than returning
    // silently, because "the check skipped its subject" is how this module spent a year with zero lakes.
    if (nearCount == 0 || landCount == 0) return

    val nearMean = nearSum / nearCount
    val landMean = landSum / landCount
    if (landMean <= 0.0) return

    if (nearMean > landMean * CIVILISATION_SUPPRESSION_RATIO) {
      fail(
        "corruption avoids civilisation",
        "mean corruption within %.0f m of a town is %.3f against %.3f over all land"
          .format(near, nearMean, landMean)
      )
    }
  }


  /**
   * Every wound stands in corrupted ground, and the log says how it got there.
   *
   * ### What this actually guards, since the placement makes half of it true by construction
   *
   * `CorruptionStage.woundLift` pins the field to 1.0 at a wound's centre, so "the corruption there is high"
   * cannot fail as arithmetic. What can fail is the *join*: this stage reads `FeatureKind.WOUND` markers out of
   * the feature store, and a `HistoryStage` that stopped emitting them - or emitted them under another kind, or
   * after the query bounds moved - would leave the lift reading an empty list and look like nothing at all. Six
   * of fifteen wounds sat on clean grass before the lift existed and every test in the module was green.
   *
   * The second half is not construction at all: a `WOUND` on the ground with no [EventKind.STAR_FELL] naming it
   * is the lighthouse failure again - four structures in the world and nothing in the chronicle saying who put
   * them there - and that one is a real assertion about [HistorySim].
   *
   * The count goes in the census rather than being required here. A world whose mana peak is at sea, in a lake
   * or inside a town's clearance legitimately has no wound; a *zero* across a whole sweep is the failure, and
   * that is what a printed figure catches and a per-world check cannot.
   */
  private fun checkWoundsAreInCorruptedGround(generated: GeneratedWorld, fail: (String, String) -> Unit) {
    val corruption = generated.world.layers[LayerId.CORRUPTION] as? FloatLayer ?: return
    val chronicle = generated.world.chronicle
    val wounds = chronicle.sitesOfKind(SiteKind.WOUND)
    if (wounds.isEmpty()) return

    val fell = chronicle.events.count { it.kind == EventKind.STAR_FELL }
    if (fell == 0) {
      fail(
        "wounds are in corrupted ground",
        "${wounds.size} wounds on the map and no STAR_FELL in the chronicle to explain any of them"
      )
      return
    }

    for (site in wounds) {
      val at = corruption.sampleBilinear(site.position.x, site.position.y)
      if (at < CorruptionStage.CORRUPTED) {
        fail(
          "wounds are in corrupted ground",
          "the wound at (${site.position.x.toInt()}, ${site.position.y.toInt()}) stands in corruption " +
              "%.2f, below the %.2f that counts as corrupted - is CorruptionStage still reading WOUND markers?"
            .format(at, CorruptionStage.CORRUPTED)
        )
        return
      }
    }
  }

  /**
   * The world has dens on it at all.
   *
   * Safe to assert unconditionally, unlike the sea-lane existence check that could not be: every world this
   * pipeline produces has land, and every land cell is handed a creature budget it spends on whatever
   * candidates it has. A zero here is the shipped-dead failure and nothing else.
   */
  private fun checkTheWorldHasSpawners(generated: GeneratedWorld, fail: (String, String) -> Unit) {
    // Nothing to say on a partial pipeline that never ran the stage; a world that ran it and produced none
    // is the failure.
    if (generated.world.features.all().none { it.kind == FeatureKind.BESTIA_SPAWN }) {
      val ran = generated.world.pipelineVersion != 0L &&
          generated.world.layers[LayerId.CORRUPTION] != null
      if (ran) fail("the world has spawners", "the spawner stage ran and produced no dens at all")
    }
  }

  /**
   * The world has a coastline at all.
   *
   * `checkLandFraction` already guarantees every world has both land and sea, so the antecedent is
   * unconditional and there is no seed this passes vacuously on.
   */
  private fun checkTheWorldHasACoastline(generated: GeneratedWorld, fail: (String, String) -> Unit) {
    if (generated.world.features.all().any { it.kind == FeatureKind.COASTLINE }) return
    if (generated.world.pipelineVersion == 0L || generated.world.layers[LayerId.ELEVATION] == null) return

    val elevation = generated.world.layers[LayerId.ELEVATION] as? FloatLayer ?: return
    val seaLevel = generated.config.seaLevel
    val land = elevation.data.count { it > seaLevel }

    fail(
      "the world has a coastline",
      "the coast stage ran and traced nothing, on a world of $land land cells " +
          "out of ${elevation.data.size}"
    )
  }

  /**
   * The coastline is about as long as a coastline should be.
   *
   * **The check that actually matters**, because a trace that emits three segments passes the existence check
   * above and looks exactly like one that works. The floor is the perimeter of a square continent of the same
   * area, which every real coastline exceeds because no real one is a square; the ceiling catches the opposite
   * failure, a trace that has come apart into fractal noise and is emitting the grid rather than the shore.
   */
  private fun checkCoastlineLengthIsPlausible(generated: GeneratedWorld, fail: (String, String) -> Unit) {
    val segments = generated.world.features.all().filter { it.kind == FeatureKind.COASTLINE }
    if (segments.isEmpty()) return

    val elevation = generated.world.layers[LayerId.ELEVATION] as? FloatLayer ?: return
    val config = generated.config
    val metres = config.baseResolution.metresPerCell
    val seaLevel = config.seaLevel

    val landCells = elevation.data.count { it > seaLevel }
    if (landCells == 0) return

    // Segments overlap by a few stations by construction, so measure the claims rather than the geometry -
    // the claims tile each loop exactly once and the geometry does not.
    var length = 0.0
    for (segment in segments) {
      val marker = segment as? MarkerFeature ?: continue
      val stations = marker.stations ?: continue
      val start = stations.valueAt(stations.channel(CoastChannels.CLAIM_START), 0)
      val end = stations.valueAt(stations.channel(CoastChannels.CLAIM_END), 0)
      length += if (end == Double.MAX_VALUE) marker.centerline.length - start else end - start
    }

    val floor = 2.0 * sqrt(landCells.toDouble()) * metres
    val ceiling = 40.0 * min(config.widthMetres, config.heightMetres)

    if (length < floor) {
      fail(
        "the coastline is a plausible length",
        "${(length / 1000).toInt()} km of shore on a world with $landCells land cells, " +
            "which cannot enclose them - the trace is losing most of the coast"
      )
      return
    }

    if (length > ceiling) {
      fail(
        "the coastline is a plausible length",
        "${(length / 1000).toInt()} km of shore, past the ${(ceiling / 1000).toInt()} km ceiling - " +
            "the trace has come apart into noise"
      )
    }
  }

  /**
   * The coastline stands at the waterline.
   *
   * The check that catches a trace run against the kilometre raster instead of the finished surface. That
   * mistake is invisible in a feature count and in a length, and shows up here as vertical error - which on the
   * coastal shelf's own gradient is hundreds of metres of horizontal error.
   *
   * **A share of the stations rather than every one of them**, and the distinction is what makes it a useful
   * check rather than a flaky one. The failure being hunted is systematic: a line traced on the wrong surface
   * is in the wrong place along its whole length, and would put nearly every station out. A handful out is
   * something else - the ocean margin's shelf step drops twelve metres over a short distance, and where the
   * ground is that steep the sub-cell interpolation and the resampling between them can move a station a couple
   * of metres vertically while barely moving it at all horizontally. Failing on one such station would be
   * asserting the grid resolution, not the surface.
   */
  private fun checkCoastlineIsAtTheWaterline(generated: GeneratedWorld, fail: (String, String) -> Unit) {
    val segments = generated.world.features.all().filter { it.kind == FeatureKind.COASTLINE }
    if (segments.isEmpty()) return

    val seaLevel = generated.config.seaLevel
    val base = generated.base

    var sampled = 0
    var stray = 0
    var worst = 0.0
    var worstAt: Vec2d? = null

    for (segment in segments) {
      val marker = segment as? MarkerFeature ?: continue
      val points = marker.centerline.points

      // The same surface the trace was run against, which is the base *plus* every feature that cuts or piles
      // onto it. Reading the bare field instead would flag a station beside a river mouth or on a delta lobe
      // for standing where the feature that shaped it says it should - an error in the check, not the trace.
      val evaluator = FeatureEvaluator(
        generated.world.features.query(marker.bbox.expanded(WATERLINE_PROBE)).filter { it.affectsHeight }
      )

      for (i in points.indices step 10) {
        val at = points[i]
        val error = evaluator.heightAt(at.x, at.y, base.heightAt(at.x, at.y)) - seaLevel

        sampled++
        if (abs(error) > WATERLINE_TOLERANCE) stray++
        if (abs(error) > abs(worst)) {
          worst = error
          worstAt = at
        }
      }
    }

    if (sampled == 0) return

    val share = stray.toDouble() / sampled
    if (share > WATERLINE_STRAY_SHARE) {
      fail(
        "the coastline stands at the waterline",
        "$stray of $sampled stations stand more than ${WATERLINE_TOLERANCE.toInt()} m from sea level " +
            "(${(share * 100).toInt()}%), worst ${"%.1f".format(worst)} m at $worstAt - " +
            "the trace is on the wrong surface"
      )
    }
  }

  /**
   * No coastline around a lake.
   *
   * The most likely extraction bug and the quietest: `FlowRouting.oceanMask` exists because water below sea
   * level is not the same question as water joined to the sea, and a trace that forgot the distinction would
   * simply grow sandy shores around every inland lake, with nothing failing anywhere.
   */
  private fun checkNoCoastlineAroundALake(generated: GeneratedWorld, fail: (String, String) -> Unit) {
    val segments = generated.world.features.all().filter { it.kind == FeatureKind.COASTLINE }
    if (segments.isEmpty()) return

    val lakeId = generated.world.layers[LayerId.LAKE_ID] as? IntLayer ?: return
    val metres = generated.config.baseResolution.metresPerCell

    for (segment in segments) {
      val marker = segment as? MarkerFeature ?: continue
      val points = marker.centerline.points

      for (i in points.indices step 10) {
        val at = points[i]
        val x = (at.x / metres).toInt().coerceIn(0, lakeId.region.width - 1)
        val y = (at.y / metres).toInt().coerceIn(0, lakeId.region.height - 1)

        if (lakeId[x, y] != 0) {
          fail("no coastline around a lake", "a station at $at stands in lake ${lakeId[x, y]}")
          return
        }
      }
    }
  }

  /** No den in the sea, and none in a lake. Two different questions, one check - `checkNoSettlementInTheSea`'s shape. */
  private fun checkSpawnersAreOnDryLand(generated: GeneratedWorld, fail: (String, String) -> Unit) {
    val elevation = generated.world.layers[LayerId.ELEVATION] as? FloatLayer ?: return
    val waterLevel = generated.world.layers[LayerId.WATER_LEVEL] as? FloatLayer ?: return
    val config = generated.config
    val metres = config.baseResolution.metresPerCell
    val seaLevel = config.seaLevel

    for (feature in generated.world.features.all()) {
      if (feature.kind != FeatureKind.BESTIA_SPAWN) continue
      val marker = feature as? PointMarker ?: continue

      val x = (marker.position.x / metres).toInt()
      val y = (marker.position.y / metres).toInt()

      if (elevation[x, y] <= seaLevel) {
        fail("spawners are on dry land", "a den at ${marker.position} is under the sea")
        return
      }
      if (!waterLevel[x, y].isNaN()) {
        fail("spawners are on dry land", "a den at ${marker.position} is under a lake")
        return
      }
    }
  }

  /** Every channel inside the range its consumer assumes. */
  private fun checkSpawnersAreWellFormed(generated: GeneratedWorld, fail: (String, String) -> Unit) {
    val params = generated.params.spawner

    for (feature in generated.world.features.all()) {
      if (feature.kind != FeatureKind.BESTIA_SPAWN) continue
      val marker = feature as? PointMarker ?: continue

      val boss = marker.attribute(SpawnerChannels.BOSS) >= 0.5
      val maxLevel = if (boss) params.bossMaxLevel else params.maxLevel
      val low = marker.attribute(SpawnerChannels.LEVEL_MIN).toInt()
      val high = marker.attribute(SpawnerChannels.LEVEL_MAX).toInt()
      val danger = marker.attribute(SpawnerChannels.DANGER)
      val pack = marker.attribute(SpawnerChannels.PACK).toInt()
      val radius = marker.attribute(SpawnerChannels.RADIUS)
      val biome = marker.attribute(SpawnerChannels.BIOME).toInt()
      val temperature = marker.attribute(SpawnerChannels.TEMPERATURE)
      val swing = marker.attribute(SpawnerChannels.TEMPERATURE_SWING)

      val problem = when {
        low < 1 || high > maxLevel -> "levels $low..$high outside 1..$maxLevel"
        low > high -> "level range $low..$high is inverted"
        danger !in 0.0..1.0 -> "danger $danger is not a share"
        pack < 1 -> "pack $pack is empty"
        radius <= 0.0 -> "radius $radius is not positive"
        biome !in net.bestia.worldgen.bio.Biome.entries.indices -> "biome ordinal $biome is out of range"
        // The tripwire for reading the climate layers wrongly. `TEMPERATURE` is at climate resolution while
        // this stage is at a kilometre, so the marker has to go through `Grid.resampled` - and indexing the
        // raw layer with the stage's own cell would look *perfectly correct on a 128-cell world*, where the
        // two resolutions coincide, and be wrong on every world large enough to coarsen climate. A plain
        // range check is the only thing that catches that without a second world to compare against.
        !temperature.isFinite() || temperature !in -100.0..100.0 ->
          "temperature $temperature is not a Celsius value; the climate layer is being read at the wrong " +
              "resolution"

        !swing.isFinite() || swing !in 0.0..100.0 -> "temperature swing $swing is not a Celsius range"
        else -> null
      }

      if (problem != null) {
        fail("spawners are well formed", "a den at ${marker.position}: $problem")
        return
      }
    }
  }

  /**
   * The world has stands on it at all.
   *
   * `checkTheWorldHasSpawners`' shape, guarded on `CANOPY_COVER` rather than on the corruption because that
   * is the layer this stage cannot work without. A zero is the shipped-dead failure.
   */
  private fun checkTheWorldHasVegetationStands(generated: GeneratedWorld, fail: (String, String) -> Unit) {
    if (generated.world.features.all().none { it.kind == FeatureKind.VEGETATION_STAND }) {
      val ran = generated.world.pipelineVersion != 0L &&
          generated.world.layers[LayerId.CANOPY_COVER] != null
      if (ran) fail("the world has vegetation stands", "the stand stage ran and produced none at all")
    }
  }

  /** No stand in the sea, and none in a lake. `checkSpawnersAreOnDryLand`'s two questions. */
  private fun checkVegetationStandsAreOnDryLand(generated: GeneratedWorld, fail: (String, String) -> Unit) {
    val elevation = generated.world.layers[LayerId.ELEVATION] as? FloatLayer ?: return
    val waterLevel = generated.world.layers[LayerId.WATER_LEVEL] as? FloatLayer ?: return
    val metres = generated.config.baseResolution.metresPerCell
    val seaLevel = generated.config.seaLevel

    for (feature in generated.world.features.all()) {
      if (feature.kind != FeatureKind.VEGETATION_STAND) continue
      val marker = feature as? PointMarker ?: continue

      val x = (marker.position.x / metres).toInt()
      val y = (marker.position.y / metres).toInt()

      if (elevation[x, y] <= seaLevel) {
        fail("vegetation stands are on dry land", "a stand at ${marker.position} is under the sea")
        return
      }
      if (!waterLevel[x, y].isNaN()) {
        fail("vegetation stands are on dry land", "a stand at ${marker.position} is under a lake")
        return
      }
    }
  }

  /** Every channel inside the range its consumer assumes. */
  private fun checkVegetationStandsAreWellFormed(generated: GeneratedWorld, fail: (String, String) -> Unit) {
    for (feature in generated.world.features.all()) {
      if (feature.kind != FeatureKind.VEGETATION_STAND) continue
      val marker = feature as? PointMarker ?: continue

      val radius = marker.attribute(VegetationStandChannels.RADIUS)
      val cover = marker.attribute(VegetationStandChannels.COVER)
      val biome = marker.attribute(VegetationStandChannels.BIOME).toInt()
      val corruption = marker.attribute(VegetationStandChannels.CORRUPTION)
      val capacity = marker.attribute(VegetationStandChannels.CAPACITY)

      val problem = when {
        radius <= 0.0 -> "radius $radius is not positive"
        cover !in 0.0..1.0 -> "cover $cover is not a share"
        biome !in net.bestia.worldgen.bio.Biome.entries.indices -> "biome ordinal $biome is out of range"
        corruption !in 0.0..1.0 -> "corruption $corruption is not a share"
        capacity < 1.0 -> "capacity $capacity would give a runtime nothing to look after"
        else -> null
      }

      if (problem != null) {
        fail("vegetation stands are well formed", "a stand at ${marker.position}: $problem")
        return
      }
    }
  }

  /**
   * A stand sits on ground that is wooded, and more wooded than the world's land average.
   *
   * The comparative clause is the one worth having. `cover > 0` is satisfied by a stage that scatters
   * uniformly over any cell with a single tree in it, which is precisely the failure a stand-placement bug
   * would produce - the absolute test would pass and every stand would be looking after a hedge.
   * `checkCanopyCoverAgreesWithTheBiome` makes the same argument about the same layer.
   */
  private fun checkVegetationStandsAreWooded(generated: GeneratedWorld, fail: (String, String) -> Unit) {
    // Present-or-skip, not bound: `meanOverLand` looks the layer up by id itself.
    if (generated.world.layers[LayerId.CANOPY_COVER] !is FloatLayer) return

    var sum = 0.0
    var count = 0

    for (feature in generated.world.features.all()) {
      if (feature.kind != FeatureKind.VEGETATION_STAND) continue
      val marker = feature as? PointMarker ?: continue

      val cover = marker.attribute(VegetationStandChannels.COVER)
      if (cover <= 0.0) {
        fail("vegetation stands are wooded", "a stand at ${marker.position} has no canopy over it at all")
        return
      }

      sum += cover
      count++
    }

    if (count == 0) return

    val atStands = sum / count
    val overLand = meanOverLand(generated, LayerId.CANOPY_COVER)

    if (atStands < overLand * STAND_COVER_MARGIN) {
      fail(
        "vegetation stands are wooded",
        "stands average %.3f canopy against %.3f over all land - they are not finding the woods"
          .format(atStands, overLand)
      )
    }
  }

  /**
   * A stand advertises a capacity the chunk tier will actually fill.
   *
   * **The one that earns its cost.** `CAPACITY` is computed in the world tier from `VegetationParams` and the
   * props are emitted in the chunk tier from the same object, and nothing else would notice if the two drifted
   * - both numbers would stay perfectly plausible. The direct analogue of the tonnage clause in
   * `checkDepositsAreWellFormed`, one tier down.
   *
   * Strided over a handful of stands, because each one materialises the column heights of every chunk its disc
   * covers. Compared with a wide tolerance on purpose: the advertisement is an expectation over a Poisson-ish
   * process and one disc is one sample of it, so this is a check against being wrong by a factor, not against
   * being wrong by a fifth.
   *
   * Under [PropScan.SAMPLED] each disc is read through a fixed grid of chunks and the count scaled back up by the
   * share of the box they stand for. The cost of a disc is very uneven - most take a fifth of a second, one that
   * sits over a town takes twenty - so capping the chunks per disc is what bounds the worst case.
   */
  private fun checkVegetationStandsAdvertiseFillableCapacity(
    generated: GeneratedWorld,
    scan: PropScan,
    fail: (String, String) -> Unit
  ) {
    val stands = generated.world.features.all()
      .filter { it.kind == FeatureKind.VEGETATION_STAND }
      .filterIsInstance<PointMarker>()
    if (stands.isEmpty()) return

    val extent = generated.config.chunkSize * generated.config.voxelSize
    val stride = maxOf(1, stands.size / CAPACITY_SAMPLES)

    val across = if (scan == PropScan.EXHAUSTIVE) Int.MAX_VALUE else CAPACITY_CHUNKS_ACROSS

    var advertised = 0.0
    var found = 0.0

    for (i in stands.indices step stride) {
      val stand = stands[i]
      val radius = stand.attribute(VegetationStandChannels.RADIUS)
      advertised += stand.attribute(VegetationStandChannels.CAPACITY)

      val fromChunkX = Math.floorDiv(((stand.position.x - radius) / extent).toLong(), 1L).toInt()
      val untilChunkX = Math.floorDiv(((stand.position.x + radius) / extent).toLong(), 1L).toInt()
      val fromChunkY = Math.floorDiv(((stand.position.y - radius) / extent).toLong(), 1L).toInt()
      val untilChunkY = Math.floorDiv(((stand.position.y + radius) / extent).toLong(), 1L).toInt()

      val chunksX = untilChunkX - fromChunkX + 1
      val chunksY = untilChunkY - fromChunkY + 1
      val columns = strata(chunksX, across)
      val rows = strata(chunksY, across)

      var counted = 0
      for (row in rows) {
        for (column in columns) {
          val inChunk = generated.propsIn(fromChunkX + column, fromChunkY + row)
          for (p in inChunk.indices) {
            if (inChunk.kindAt(p) != PropKind.TREE) continue
            val dx = inChunk.xAt(p) - stand.position.x
            val dy = inChunk.yAt(p) - stand.position.y
            if (dx * dx + dy * dy <= radius * radius) counted++
          }
        }
      }

      // Each chunk read stands for its share of the box: exactly 1.0 when all of them were.
      found += counted * (chunksX.toDouble() * chunksY / (columns.size * rows.size))
    }

    if (advertised <= 0.0) return

    val ratio = found / advertised
    if (ratio < CAPACITY_MIN_RATIO || ratio > CAPACITY_MAX_RATIO) {
      fail(
        "vegetation stands advertise a fillable capacity",
        "stands advertise %.0f trees and the chunk tier emits %.0f%s, a ratio of %.2f - the two tiers disagree "
            .format(advertised, found, if (scan == PropScan.SAMPLED) " (sampled)" else "", ratio) +
            "about the entity lattice"
      )
    }
  }

  /**
   * Which of [count] chunks a scan reads: all of them, or the middle one of each of [samples] equal strata
   * when there are more than that. See [CAPACITY_CHUNKS_ACROSS] for why the middle and not the first.
   */
  private fun strata(count: Int, samples: Int): IntArray =
    if (count <= samples) IntArray(count) { it } else IntArray(samples) { ((it + 0.5) * count / samples).toInt() }

  /**
   * Every prop stands on its own ground, in its own chunk, under its own name.
   *
   * Three properties in one traversal because they share the expensive part. The `ground` equality is asserted
   * **exactly**, with no tolerance: the only way to be a little bit wrong here is to have sampled the base
   * heightfield instead of the stamped column heights, and that is a defect the tolerance would hide.
   * `WildSpawnerService.resolve` has exactly that bug shape for a den's z.
   *
   * An exact assertion only earns its keep while both sides convert a world position to a column the *same*
   * way, and for a while they did not - see [WorldConfig.voxelOf]. A tolerance would have hidden that too,
   * and worse: the symptom was a millimetre-scale height difference reported under a message accusing the
   * heightfield, which is the wrong place to go looking.
   */
  /**
   * No tree stands in the yard of a building.
   *
   * The tripwire for `SettlementCover`, which is skipped wholesale for a chunk with no settlement near it -
   * most of the world - so a version of it that never ran would look exactly like one that worked.
   *
   * The yard and not the thinning, because only the yard can be asserted from **one** world. Whether a town
   * is thinner than it would have been is a question about the same ground generated twice, and the first
   * draft of this check asked it of two different patches of ground instead: the town's, and a ring of
   * country beside it. That compares biomes, not rules - measured over the reference seeds it read 0.75 and
   * 0.28 with the thinning switched off, comfortably inside any threshold worth setting. `VegetationTest`
   * asks the real question, where a fixture can build both halves.
   *
   * Read off the live tuning rather than a constant here, so a params file that widens the yard widens what
   * is checked instead of failing the sweep.
   *
   * Under [PropScan.SAMPLED] only chunks a yard reaches into are candidates - a tree can stand in a yard only in
   * a chunk the yard overlaps - and [YARD_CHUNK_BUDGET] of those are read, evenly through them. Blind sampling of
   * the town's window was tried and is useless here: a town thins its trees to about a tenth of one a chunk, so a
   * hundred chunks picked without looking see none. The window itself is up to 1 681 chunks, which is where the
   * exhaustive scan's half a minute goes.
   */
  private fun checkNoTreeStandsInAYard(
    generated: GeneratedWorld,
    scan: PropScan,
    fail: (String, String) -> Unit
  ) {
    if (generated.world.layers[LayerId.CANOPY_COVER] == null) return

    val yard = generated.params.vegetation.buildingYard
    if (yard <= 0.0) return

    val town = generated.world.features.all()
      .filterIsInstance<PointFeature>()
      .filter { it.kind == FeatureKind.SETTLEMENT_GRADING }
      .maxByOrNull { it.radius } ?: return

    val buildings = generated.world.features
      .query(Aabb.around(listOf(town.center)).expanded(town.radius))
      .filterIsInstance<FootprintFeature>()
      .filter { it.kind == FeatureKind.BUILDING }
    if (buildings.isEmpty()) return

    val extent = generated.config.chunkExtent
    val centreX = (town.center.x / extent).toInt()
    val centreY = (town.center.y / extent).toInt()
    val span = ((town.radius * 0.5) / extent).toInt()
    if (span <= 0) return

    var trees = 0

    /** Reads one chunk's trees; false once a violation has been reported. */
    fun scanChunk(chunkX: Int, chunkY: Int): Boolean {
      val inChunk = generated.propsIn(chunkX, chunkY)
      for (i in inChunk.indices) {
        if (inChunk.kindAt(i) != PropKind.TREE) continue
        trees++
        val x = inChunk.xAt(i)
        val y = inChunk.yAt(i)
        val inYard = buildings.firstOrNull { it.within(x, y, yard) } ?: continue
        fail(
          "no tree stands in the yard of a building",
          "a tree at ($x,$y) stands inside the ${"%.0f".format(yard)} m yard of building " +
              "${inYard.id} - the chunk tier is not keeping vegetation off the ground beside a house"
        )
        return false
      }
      return true
    }

    if (scan == PropScan.SAMPLED) {
      // No habit-six guard below: a hundred chunks cannot tell a sparse town from a treeless one.
      val reached = chunksReachedByAYard(
        buildings, yard, extent, centreX - span..centreX + span, centreY - span..centreY + span
      )
      for (k in strata(reached.size, YARD_CHUNK_BUDGET)) {
        val key = reached[k]
        if (!scanChunk(key.toInt(), (key shr 32).toInt())) return
      }
      return
    }

    for (chunkY in centreY - span..centreY + span) {
      for (chunkX in centreX - span..centreX + span) {
        if (!scanChunk(chunkX, chunkY)) return
      }
    }

    // Habit six: a town with no tree near it at all would pass every line above without asking anything.
    if (trees == 0) {
      fail(
        "no tree stands in the yard of a building",
        "the largest settlement has no tree within half its radius, so the yard rule was never exercised"
      )
    }
  }

  /**
   * The chunks within [xs] by [ys] that some building's yard overlaps, in row order, each packed as
   * `chunkY shl 32 or chunkX` so the list sorts without a comparator and holds no boxed pairs.
   */
  private fun chunksReachedByAYard(
    buildings: List<FootprintFeature>,
    yard: Double,
    extent: Double,
    xs: IntRange,
    ys: IntRange
  ): LongArray {
    val reached = java.util.TreeSet<Long>()
    for (building in buildings) {
      val box = building.bbox.expanded(yard)
      val fromX = maxOf(xs.first, floor(box.minX / extent).toInt())
      val untilX = minOf(xs.last, floor(box.maxX / extent).toInt())
      val fromY = maxOf(ys.first, floor(box.minY / extent).toInt())
      val untilY = minOf(ys.last, floor(box.maxY / extent).toInt())

      for (chunkY in fromY..untilY) {
        for (chunkX in fromX..untilX) {
          reached.add((chunkY.toLong() shl 32) or (chunkX.toLong() and 0xFFFFFFFFL))
        }
      }
    }
    return reached.toLongArray()
  }

  private fun checkPropsAreWellPlaced(generated: GeneratedWorld, fail: (String, String) -> Unit) {
    if (generated.world.layers[LayerId.CANOPY_COVER] == null) return

    val config = generated.config
    val extent = config.chunkExtent
    val chunksAcross = (config.widthCells * config.baseResolution.metresPerCell / extent).toInt()
    if (chunksAcross <= 0) return

    val stride = maxOf(1, chunksAcross / PROP_PLACEMENT_SAMPLES)
    val names = HashSet<Long>()
    var checked = 0

    var chunkY = 0
    while (chunkY < chunksAcross) {
      var chunkX = 0
      while (chunkX < chunksAcross) {
        val heights = generated.columns.heights(ChunkPos(chunkX, chunkY), 0)
        val props = generated.materializer.propsIn(chunkX, chunkY, heights)

        for (i in props.indices) {
          if (!names.add(props.identityAt(i))) {
            fail(
              "props are well placed",
              "two props share the name ${props.identityAt(i)} - stored state would collide"
            )
            return
          }

          // `config.voxelOf`/`chunkOf`, not a local `floor(x / voxelSize)`. This check used to spell the
          // conversion out itself, and it had drifted from the one every producer uses: theirs snaps to the
          // millimetre grid first so two chunks reaching the same trunk cannot disagree about which column
          // it stands in, and plain `floor` does not. The two agree everywhere except in the top half
          // millimetre of a voxel, so the drift stayed invisible until a world put a tree 0.47 mm below a
          // boundary - and then reported it as the heightfield bug below, which it was not.
          val columnX = config.chunkOf(props.xAt(i)).toLong()
          val columnY = config.chunkOf(props.yAt(i)).toLong()
          if (columnX.toInt() != chunkX || columnY.toInt() != chunkY) {
            fail(
              "props are well placed",
              "a prop at (${props.xAt(i)},${props.yAt(i)}) was emitted by chunk ($chunkX,$chunkY) but stands " +
                  "in ($columnX,$columnY)"
            )
            return
          }

          val localX = (config.voxelOf(props.xAt(i)) - chunkX.toLong() * config.chunkSize).toInt()
          val localY = (config.voxelOf(props.yAt(i)) - chunkY.toLong() * config.chunkSize).toInt()

          if (heights[localX, localY] != props.groundAt(i)) {
            fail(
              "props are well placed",
              "a prop at (${props.xAt(i)},${props.yAt(i)}) sits at ${props.groundAt(i)} where its column " +
                  "reads ${heights[localX, localY]} - somebody sampled the base heightfield"
            )
            return
          }

          checked++
        }

        chunkX += stride
      }
      chunkY += stride
    }

    if (checked == 0) {
      fail("props are well placed", "no prop was found anywhere in the sampled chunks, so nothing was checked")
    }
  }

  /**
   * Every POI marker names one instance of a catalogue entry and stands above the water.
   *
   * `PoiStage` tests standing water on the kilometre raster, which cannot see a vector pond the chunk tier fills,
   * so the water claim is measured here against the real column.
   */
  private fun checkPoisStand(generated: GeneratedWorld, fail: (String, String) -> Unit) {
    val config = generated.config
    val surface = generated.materializer.surface
    val seen = HashSet<Pair<PoiKind, Int>>()

    val markers = generated.world.features.all()
      .filter { it.kind == FeatureKind.POI }
      .filterIsInstance<PointMarker>()

    for (marker in markers) {
      val where = "(${marker.position.x},${marker.position.y})"
      val kind = PoiKind.entries.getOrNull(marker.attribute(PoiChannels.KIND).toInt())
      if (kind == null) {
        fail("POIs stand", "the POI at $where names catalogue entry ${marker.attribute(PoiChannels.KIND)}")
        continue
      }

      val instanceId = marker.attribute(PoiChannels.INSTANCE_ID).toInt()
      if (instanceId !in 0 until kind.count || !seen.add(kind to instanceId)) {
        fail("POIs stand", "the ${kind.label} at $where is instance $instanceId, outside 0..${kind.count - 1} or twice")
      }

      val voxelX = config.voxelOf(marker.position.x)
      val voxelY = config.voxelOf(marker.position.y)
      val chunk = ChunkPos(config.chunkOf(marker.position.x), config.chunkOf(marker.position.y))
      val ground = generated.columns.heights(chunk, halo = 0)[
        (voxelX - chunk.x.toLong() * config.chunkSize).toInt(),
        (voxelY - chunk.y.toLong() * config.chunkSize).toInt()
      ]
      val water = surface.waterLevelAt(marker.position.x, marker.position.y)
      if (water > ground) {
        fail("POIs stand", "the ${kind.label} at $where stands at $ground under water at $water")
      }
    }
  }

  /**
   * Nothing above the cap inside the ring around a home village.
   *
   * The check that is invisible until a level-one master walks out of the gate and is eaten. Skips cleanly
   * on a world history emptied of home candidates, which is legitimate and rare.
   */
  private fun checkSpawnersNearHomeAreGentle(generated: GeneratedWorld, fail: (String, String) -> Unit) {
    val homes = SettlementSpawnPoints.choose(generated)
    if (homes.isEmpty()) return

    val params = generated.params.spawner
    val wrap = WorldWrap(generated.config)

    for (feature in generated.world.features.all()) {
      if (feature.kind != FeatureKind.BESTIA_SPAWN) continue
      val marker = feature as? PointMarker ?: continue

      val near = homes.any {
        wrap.distance(marker.position.x, marker.position.y, it.position.x, it.position.y) <
            params.homeSafeRadius
      }
      if (!near) continue

      val high = marker.attribute(SpawnerChannels.LEVEL_MAX).toInt()
      if (high > params.homeMaxLevel) {
        fail(
          "spawners near home are gentle",
          "a den at ${marker.position} reaches level $high inside the home ring"
        )
        return
      }
    }
  }

  /**
   * Corrupted land is endgame and settled country is not.
   *
   * **Two-sided deliberately.** A one-sided "corrupted land is level eighty" passes against a danger field
   * that is a constant eighty everywhere, which is a world with no ramp in it at all - and that is the
   * likelier bug, because a broken weighted sum saturates rather than zeroing.
   *
   * ### The settled half is a ratio, and it was an absolute
   *
   * It read `mean level near civilisation <= 35`, and that number is only meaningful on a world with a normal
   * amount of civilisation on it. A 200-seed sweep found seed 184: eleven settlements over a 192 km world,
   * most of them in hard country, near-town mean level 42.7. Nothing was wrong with the spawn ramp - the world
   * simply has very little settled country, and what it has is in the mountains. The same seed fails the
   * absolute with the blight switched off entirely (39.9), so this was never about the mana.
   *
   * The claim worth making is *the country around people is gentler than the wilderness*, which is a contrast
   * and does not depend on how much of either there is. Measured over twenty seeds the ratio runs 0.41 to 0.71
   * with a median of 0.51, and seed 184 sits at 0.82 - still the outlier, and now legibly so rather than as a
   * pass/fail cliff. `checkCorruptionAvoidsCivilisation` made this exact move for this exact reason, and its
   * KDoc says so: "a ratio, so it does not move when the target does".
   *
   * What that trades away, stated plainly: a ramp uniformly *half* as steep would keep its ratio and pass here.
   * The counter is `spawnerCensus`, whose four band counts the sweep prints per seed - a flattened ramp empties
   * the 1-8 band, and a zero there is visible on every line.
   */
  private fun checkSpawnersRespectCorruption(generated: GeneratedWorld, fail: (String, String) -> Unit) {
    val params = generated.params.spawner

    var corruptedSum = 0.0
    var corruptedCount = 0
    var settledSum = 0.0
    var settledCount = 0
    var worldSum = 0.0
    var worldCount = 0

    val civDistance = generated.world.layers[LayerId.CIVILISATION_DISTANCE] as? FloatLayer ?: return
    val metres = generated.config.baseResolution.metresPerCell

    for (feature in generated.world.features.all()) {
      if (feature.kind != FeatureKind.BESTIA_SPAWN) continue
      val marker = feature as? PointMarker ?: continue

      val level = marker.attribute(SpawnerChannels.LEVEL_MIN)
      worldSum += level
      worldCount++

      if (marker.attribute(SpawnerChannels.CORRUPTION) >= CorruptionStage.CORRUPTED) {
        corruptedSum += level
        corruptedCount++
      }

      val x = (marker.position.x / metres).toInt()
      val y = (marker.position.y / metres).toInt()
      if (civDistance[x, y] <= SETTLED_RANGE_METRES) {
        settledSum += level
        settledCount++
      }
    }

    if (corruptedCount > 0) {
      val mean = corruptedSum / corruptedCount
      if (mean < params.corruptedMinLevel - params.levelSpread) {
        fail(
          "spawners respect corruption",
          "mean level in corrupted land is %.1f, below the band floor".format(mean)
        )
      }
    }

    // A world history emptied entirely has no settled country to compare, which is a legitimate seed and not
    // something to assert about.
    if (settledCount > 0 && worldCount > 0) {
      val settledMean = settledSum / settledCount
      val worldMean = worldSum / worldCount
      if (worldMean > 0.0 && settledMean > worldMean * SETTLED_MAX_LEVEL_RATIO) {
        fail(
          "spawners respect corruption",
          ("mean level within %d m of a road or town is %.1f against %.1f over the whole world " +
              "(%.2f of it, limit %.2f)").format(
            SETTLED_RANGE_METRES.toInt(), settledMean, worldMean,
            settledMean / worldMean, SETTLED_MAX_LEVEL_RATIO
          )
        )
      }
    }
  }

  /**
   * Every cell of the world belongs to a region, and every region has a name and one element.
   *
   * Coverage is the entire promise of the place-name system: a hole in the partition is a corner of the
   * world where a player is told nothing, and it is invisible until somebody walks into it. The rest are
   * the failures that would leave the system technically working and useless - one region for the whole
   * world, no land in any of them, a blank name, or a name covering both a bay and the hill above it.
   *
   * Builds the partition itself rather than taking one, because nothing in the pipeline produces it and a
   * caller that forgot to pass one would silently check nothing.
   */
  private fun checkEveryCornerOfTheWorldIsNamed(
    generated: GeneratedWorld,
    fail: (String, String) -> Unit
  ) {
    // A partial pipeline has no biomes to partition on, and saying nothing is right there.
    if (generated.world.layers[LayerId.BIOME] == null) return

    val regions = PlaceRegions.of(generated.world)
    val config = generated.config

    if (regions.count < 2) {
      fail("the world is divided into regions", "the partition produced ${regions.count} region(s)")
      return
    }

    if (regions.landCount == 0) {
      fail("some region holds land", "every one of ${regions.count} regions is water")
    }

    val blank = regions.regions.filter { it.name.isBlank() }
    if (blank.isNotEmpty()) {
      fail("every region has a name", "${blank.size} region(s) rendered a blank name")
    }

    val mixed = regions.regions.filter {
      if (it.isWater) it.landShare >= 0.5 else it.landShare <= 0.5
    }
    if (mixed.isNotEmpty()) {
      val first = mixed.first()
      fail(
        "no region spans the coastline",
        "${first.name} is ${if (first.isWater) "water" else "land"} at a land share of ${first.landShare}"
      )
    }

    // Every cell centre in the world, because coverage is not a property a sample can establish: one
    // unreached island is one place a player can stand and be told nothing.
    val step = config.baseResolution.metresPerCell
    var y = step * 0.5
    while (y < config.heightMetres) {
      var x = step * 0.5
      while (x < config.widthMetres) {
        val index = regions.indexAt(x, y)
        if (index !in 0 until regions.count) {
          fail("every position resolves to a region", "($x, $y) resolved to region $index")
          return
        }
        x += step
      }
      y += step
    }
  }
}
