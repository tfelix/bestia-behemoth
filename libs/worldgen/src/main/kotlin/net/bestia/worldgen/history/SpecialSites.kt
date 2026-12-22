package net.bestia.worldgen.history

import net.bestia.worldgen.bio.Biome
import net.bestia.worldgen.core.CellRegion
import net.bestia.worldgen.core.FloatLayer
import net.bestia.worldgen.core.GenContext
import net.bestia.worldgen.core.LayerId
import net.bestia.worldgen.core.Faction
import net.bestia.worldgen.fields.SeaDistance
import net.bestia.worldgen.resource.DepositChannels
import net.bestia.worldgen.karst.CaveChannels
import net.bestia.worldgen.vector.FeatureKind
import net.bestia.worldgen.vector.MarkerFeature
import net.bestia.worldgen.vector.PointMarker
import net.bestia.worldgen.vector.Vec2d
import net.bestia.worldgen.voxel.SurfaceSampler
import kotlin.math.max
import kotlin.math.min

/**
 * One place a special site could be built, found by reading the terrain.
 *
 * [quality] ranks candidates against each other and means something different per kind - ore richness for a
 * mine, how enclosed a saddle is for a fort. [detail] carries the one integer a kind needs to name what it is
 * built on, which today is only the mine's [net.bestia.worldgen.resource.ResourceType] ordinal.
 */
class SiteCandidate(
  val position: Vec2d,
  val quality: Double,
  val detail: Int = -1,
  /** Metres above sea level for a candidate that is not on the ground, or NaN. Only caves use it. */
  val elevation: Double = Double.NaN
)

/**
 * Where each kind of built site *could* go. Terrain, not history.
 *
 * **The split is the point.** Deciding where a fort can stand needs the elevation grid, the ore deposits and
 * the distance-to-ocean field; deciding whether a civilisation ever builds one needs a thousand years of war
 * and technology. Those are different jobs with different inputs, so the terrain half is done here - in the
 * stage, which has a [GenContext] - and handed to [HistorySim] as plain data. The simulation stays a pure
 * function over facts, which is what lets it be tested without a world.
 *
 * It is also the same division the architecture document already makes about settlements: **history does not
 * place settlements**, they are already where the land is good and history dates them. A built site is placed
 * by the ground and founded by the simulation, which is that rule one level down.
 */
class SpecialSiteCandidates(
  val mines: List<SiteCandidate>,
  val monasteries: List<SiteCandidate>,
  val forts: List<SiteCandidate>,
  val lighthouses: List<SiteCandidate>,

  /**
   * The back of every cave system: somewhere to hide something and not be followed.
   *
   * Not a place anybody *builds*, unlike the four above, which is why it is worth saying what it is doing in
   * this class. The division this class exists for still holds - the terrain decides where a cave's deep end
   * is, and a thousand years of war decides whether anybody ever had reason to run to one.
   */
  val caves: List<SiteCandidate> = emptyList(),

  /**
   * The peaks of the mana field: where something came down, and where the corruption pools.
   *
   * Not a place anybody builds either, and for a stronger reason than a cave - a cave is at least somewhere a
   * person could go. This is the one candidate list that is a statement about the *world* rather than about
   * what a civilisation could do with it, which is why the simulation founds these before it founds anything
   * else and without asking whether a civ exists.
   *
   * [SiteCandidate.quality] is the raw mana density, which `ManaStage` rank-normalises over land - so a
   * quality of 0.97 means "the top three percent of the world's mana", comparable within a world and
   * deliberately not across worlds.
   */
  val wounds: List<SiteCandidate> = emptyList(),

  /**
   * Where each Order could raise a shrine, keyed by Order.
   *
   * A map rather than three fields because the three lists are the *same* question asked with a different
   * predicate, and a caller iterating `Order.entries` should not have to know which field belongs to which -
   * `HistorySim.raiseShrines` looks up the Order it is acting for and that is the whole of the join.
   *
   * Empty on a world whose `OrderInfluence` is absent: the scans are three full sweeps of the elevation grid,
   * and running them for a simulation that will never read them is the one avoidable cost this subsystem has.
   */
  val shrines: Map<Faction, List<SiteCandidate>> = emptyMap(),

  /**
   * The harsh country a traveller could die in: desert, badlands, cold desert and ice.
   *
   * Not a place anybody builds, like [caves] and [wounds], and the *reason* a list of them is here is worth
   * stating because it is the one candidate list that exists to hold a **grave** rather than a structure.
   *
   * `buryFigure` puts every tomb 320 m from the dead figure's home town, and settlements are placed by
   * habitability - which is exactly why no world had a tomb in a desert: the only sites in the deep waste were
   * the wounds, and a wound is not the kind of place a caravan is lost. Meanwhile `Person.slainAt` has always
   * recorded *where somebody actually died* and `buryFigure` has always thrown it away for the tomb's position.
   * This list is what makes that field mean something: somewhere a person had a reason to cross, far enough out
   * that not coming back is plausible.
   *
   * [SiteCandidate.quality] is the biome's own `SpawnHostility`-style harshness times how far out it is, so the
   * deepest desert ranks above the fringe of it - a barrow at the edge of the sand is a barrow beside a road.
   */
  val wastes: List<SiteCandidate> = emptyList(),

  /** Dry land, best farthest from every settlement site: where a world boss withdraws to on land. */
  val remote: List<SiteCandidate> = emptyList(),

  /** Deep open sea, best farthest from every settlement site: where a sea-going world boss withdraws to. */
  val deeps: List<SiteCandidate> = emptyList(),

  /** Metres the ground stands above the sea or lake there, for a site put beside a town rather than on this list. */
  val freeboardAt: (Vec2d) -> Double = { Double.POSITIVE_INFINITY }
) {

  companion object {

    val EMPTY = SpecialSiteCandidates(emptyList(), emptyList(), emptyList(), emptyList())

    /**
     * Reads the world for every kind of candidate.
     *
     * Every scan is capped and every result is mutually separated, because these lists are consumed by a
     * simulation that founds at most one site per civilisation per pass - so a thousand candidates would cost
     * a thousand times as much to build and be indistinguishable in the output from twenty.
     */
    fun read(
      ctx: GenContext,
      region: CellRegion,
      facts: List<SiteFacts>,
      params: HistoryParams
    ): SpecialSiteCandidates {
      val elevation = ctx.layers.float(LayerId.ELEVATION)
      val habitability = ctx.layers.float(LayerId.HABITABILITY)
      val waterLevel = ctx.layers.float(LayerId.WATER_LEVEL)
      val lakeId = ctx.layers.int(LayerId.LAKE_ID)
      val seaLevel = ctx.config.seaLevel

      return SpecialSiteCandidates(
        mines = mines(ctx, region, facts, params, elevation, seaLevel),
        monasteries = monasteries(region, facts, params, elevation, habitability, waterLevel, seaLevel),
        forts = forts(region, facts, params, elevation, waterLevel, seaLevel),
        lighthouses = lighthouses(region, facts, params, elevation, SeaDistance.of(waterLevel, lakeId), seaLevel),
        caves = caves(ctx, region),
        wounds = wounds(ctx, region, facts, params, elevation, waterLevel, seaLevel),
        // Skipped entirely when the Orders play no part, which is three sweeps of the elevation grid saved on
        // every world that has no predecessor. A guard on cost, not on correctness: `raiseShrines` returns on
        // the same condition, so an empty map and a full one produce the same chronicle there.
        shrines = if (params.orderInfluence.isAbsent) {
          emptyMap()
        } else {
          shrines(ctx, region, facts, params, elevation, waterLevel, seaLevel)
        },
        wastes = wastes(ctx, region, facts, params, elevation, waterLevel, seaLevel),
        remote = remote(region, facts, params, elevation, waterLevel, seaLevel),
        deeps = deeps(region, facts, params, elevation, seaLevel),
        freeboardAt = { at ->
          elevation.sampleBilinear(at.x, at.y) -
              SurfaceSampler.standingWaterAt(lakeId, waterLevel, seaLevel, at.x, at.y)
        }
      )
    }

    /**
     * The deep waste: harsh ground far enough from any town that a traveller who died there stays lost.
     *
     * Two filters and a ranking, and the near limit is the load-bearing one. Without it the best candidates are
     * the *fringe* of every desert - which is where the roads are, because a road skirts the sand - and a barrow
     * there is a barrow beside a road rather than a thing somebody has to go looking for. So this reuses
     * [HistoryParams.monasteryClearance] for the near edge: that constant already means "far enough out that
     * nobody is watching", which is the same distance for a hermit and for a grave nobody found.
     *
     * The far edge is [HistoryParams.seerRange], for the reason that parameter exists: this is one person
     * choosing to cross something rather than a civilisation deciding to work there, so the reach is generous.
     */
    private fun remote(
      region: CellRegion,
      facts: List<SiteFacts>,
      params: HistoryParams,
      elevation: FloatLayer,
      waterLevel: FloatLayer,
      seaLevel: Double
    ): List<SiteCandidate> {
      return scan(region, params) { position ->
        if (!isDryGround(elevation, position, seaLevel, params.siteFreeboard)) return@scan null
        if (!isClearOfStandingWater(waterLevel, region, position)) return@scan null
        val nearest = facts.minOfOrNull { it.position.distanceTo(position) } ?: return@scan null
        SiteCandidate(position, nearest)
      }
    }

    private fun deeps(
      region: CellRegion,
      facts: List<SiteFacts>,
      params: HistoryParams,
      elevation: FloatLayer,
      seaLevel: Double
    ): List<SiteCandidate> {
      return scan(region, params) { position ->
        if (seaLevel - elevation.sampleBilinear(position.x, position.y) < params.oceanLairDepth) return@scan null
        val nearest = facts.minOfOrNull { it.position.distanceTo(position) } ?: return@scan null
        SiteCandidate(position, nearest)
      }
    }

    private fun wastes(
      ctx: GenContext,
      region: CellRegion,
      facts: List<SiteFacts>,
      params: HistoryParams,
      elevation: FloatLayer,
      waterLevel: FloatLayer,
      seaLevel: Double
    ): List<SiteCandidate> {
      val biome = ctx.layers.int(LayerId.BIOME)

      return scan(region, params) { position ->
        if (!isDryGround(elevation, position, seaLevel, params.siteFreeboard)) return@scan null
        if (!isClearOfStandingWater(waterLevel, region, position)) return@scan null

        val here = Biome.entries.getOrNull(biome.sampleNearest(position.x, position.y)) ?: return@scan null
        val harshness = WASTE_HARSHNESS[here] ?: return@scan null

        // Out past the last farm, and not so far that nobody had a reason to be going that way.
        val nearest = facts.minOfOrNull { it.position.distanceTo(position) } ?: return@scan null
        if (nearest < params.monasteryClearance || nearest > params.seerRange) return@scan null

        val remoteness = ((nearest - params.monasteryClearance) /
            (params.seerRange - params.monasteryClearance)).coerceIn(0.0, 1.0)

        // Floored on each factor rather than a bare product, for `monasteries`' reason: a product of sub-unit
        // preferences is small almost everywhere and flattens the ranking.
        SiteCandidate(position, harshness * (0.4 + 0.6 * remoteness))
      }
    }

    /**
     * Where each of the three Orders would put a shrine, which is a different question for each of them.
     *
     * The siting *is* the characterisation, and that is why this is three scans rather than one with a
     * parameter. An Order's conviction says where its working has to be done:
     *
     * - **Chaos** works where the mana is strongest, so its cairns go towards a wound. The one kind that wants
     *   to be near the thing everything else avoids.
     * - **Eternity** works on the frontier of what it is holding back, so its ward stones go on ground where
     *   the mana is *rising* but has not yet taken the fields - see [HistoryParams.shrineFrontierMana] for why
     *   that is below the blight threshold rather than above it.
     * - **The Circle** measures, so its circles go on high ground with a clear horizon. Height for its own
     *   sake, which none of the other scans in this file want: a monastery's height term is a proxy for
     *   defensibility and a lighthouse's is relative to its distance from the water.
     *
     * All three share the clearance and dry-ground filters every built site uses, and all three are separated
     * and capped by [scan] like any other kind.
     */
    private fun shrines(
      ctx: GenContext,
      region: CellRegion,
      facts: List<SiteFacts>,
      params: HistoryParams,
      elevation: FloatLayer,
      waterLevel: FloatLayer,
      seaLevel: Double
    ): Map<Faction, List<SiteCandidate>> {
      // The raw geological field, like `wounds` reads and for the same reason: this stage runs before
      // `CorruptionStage`, so the only mana field in existence is the one the ground has.
      val mana = if (ctx.layers.contains(LayerId.MANA_POTENTIAL)) ctx.layers.float(LayerId.MANA_POTENTIAL) else null

      /** Shared by all three: out of town, on dry land, not in a lake. */
      fun sitable(position: Vec2d): Boolean {
        if (!isDryGround(elevation, position, seaLevel, params.siteFreeboard)) return false
        if (!isClearOfStandingWater(waterLevel, region, position)) return false
        // A shrine stands apart from the town that tends it. The reach half - that some town is near enough to
        // have raised it at all - is the simulation's, in `raiseShrines`, because it depends on which towns are
        // standing in the year it goes up.
        return facts.none { it.position.distanceTo(position) < params.shrineClearance }
      }

      val chaos = scan(region, params) { position ->
        if (mana == null) return@scan null
        if (!sitable(position)) return@scan null
        val density = mana.sampleBilinear(position.x, position.y)
        if (density.isNaN()) return@scan null
        // Towards a wound, but not required to *be* one - a cairn at the rim of a blighted province is a place
        // people went to, and the peaks themselves are already taken by `wounds` and cleared of settlement.
        if (density < params.blightMana) return@scan null
        SiteCandidate(position, density)
      }

      val eternity = scan(region, params) { position ->
        if (mana == null) return@scan null
        if (!sitable(position)) return@scan null
        val density = mana.sampleBilinear(position.x, position.y)
        if (density.isNaN()) return@scan null
        // The band between "the mana is noticeable here" and "the fields have already failed". A ward stone
        // above the blight threshold would stand inside ground nobody farmed, which is the `require` in
        // `HistoryParams` stated as a filter.
        if (density < params.shrineFrontierMana || density >= params.blightMana) return@scan null
        // Best where the frontier is sharpest: high mana for a place still worth defending.
        SiteCandidate(position, density)
      }

      val circle = scan(region, params) { position ->
        if (!sitable(position)) return@scan null
        val ground = elevation.sampleBilinear(position.x, position.y)
        val step = params.saddleSpan
        // A clear horizon, measured the way `forts` measures a saddle and with the opposite sign: this wants
        // ground that stands *above* its neighbours on both axes rather than a gap between shoulders.
        val relief = ground - maxOf(
          elevation.sampleBilinear(position.x - step, position.y),
          elevation.sampleBilinear(position.x + step, position.y),
          elevation.sampleBilinear(position.x, position.y - step),
          elevation.sampleBilinear(position.x, position.y + step)
        )
        if (relief < params.saddleRelief) return@scan null
        SiteCandidate(position, relief)
      }

      return mapOf(Faction.CHAOS to chaos, Faction.ETERNITY to eternity, Faction.CIRCLE to circle)
    }

    /**
     * The highest-mana places on land, mutually far apart: where the star came down.
     *
     * Reads [LayerId.MANA_POTENTIAL] - the **raw** geological field, before any settlement has quenched
     * anything, because `mana` runs before `settlements` and `corruption` runs after `history`. That ordering
     * is deliberate and it is what makes this causally right: the star fell where it fell, people later built
     * where they could, and the corruption that survives is what their walls and roads failed to hold back.
     *
     * Three filters, and each earns its place:
     *
     * - **Land, with freeboard and clear of standing water.** A wound at the bottom of a lake is a wound
     *   nobody can walk to, and a chunk's detail noise can put a barely-dry centre under water - the same
     *   argument [isDryGround] and [isClearOfStandingWater] make for a monastery, and a wound is six times
     *   wider than a cloister.
     * - **Clear of every settlement site.** Partly because a 260 m crater through somebody's market square is
     *   a layout problem, and partly for a reason that only shows up two stages later: a settlement suppresses
     *   corruption for kilometres around it, so a wound beside a town would come out sitting on *clean* ground
     *   and the one invariant that checks these would be measuring nothing.
     * - **Above [HistoryParams.woundMana].** Mana is a percentile over land, so this is literally "the top
     *   tenth". A world whose peak is lower than that has no wound, and that is an answer rather than a
     *   failure - though it does not happen on any seed measured so far.
     *
     * Separated by [HistoryParams.woundSeparation], which is far wider than [HistoryParams.siteSeparation]:
     * two wounds a province apart are the same wound as far as a player is concerned.
     */
    private fun wounds(
      ctx: GenContext,
      region: CellRegion,
      facts: List<SiteFacts>,
      params: HistoryParams,
      elevation: FloatLayer,
      waterLevel: FloatLayer,
      seaLevel: Double
    ): List<SiteCandidate> {
      if (!ctx.layers.contains(LayerId.MANA_POTENTIAL)) return emptyList()
      val mana = ctx.layers.float(LayerId.MANA_POTENTIAL)

      val found = ArrayList<SiteCandidate>()
      val metres = region.resolution.metresPerCell
      val stride = max(1, (params.candidateStride / metres).toInt())

      var y = 0
      while (y < region.height) {
        var x = 0
        while (x < region.width) {
          val position = Vec2d((region.minX + x + 0.5) * metres, (region.minY + y + 0.5) * metres)
          val density = mana.sampleBilinear(position.x, position.y)

          if (density >= params.woundMana &&
            isDryGround(elevation, position, seaLevel, params.siteFreeboard) &&
            isClearOfStandingWater(waterLevel, region, position) &&
            facts.none { it.position.distanceTo(position) < params.woundClearance }
          ) {
            found.add(SiteCandidate(position, density))
          }

          x += stride
        }
        y += stride
      }

      found.sortByDescending { it.quality }
      return separate(found, params.woundSeparation, params.maxWounds)
    }

    /**
     * Every ore deposit rich enough, shallow enough and close enough to somewhere that could work it.
     *
     * The deposits are read off the `ORE_DEPOSIT` markers rather than off [LayerId.RESOURCE_VALUE], which is
     * the whole reason the vector tier carries them - the same argument `VolcanismStage.arcVents` makes
     * about faults. The smoothed field says "there is something worth having near here" and cannot say *what*,
     * and a mine that cannot name what it extracts is a hole in the ground.
     *
     * A mine sits **at** its deposit, so the join is positional and an invariant can check it by looking for a
     * deposit under the mine. That is cheaper and harder to get wrong than storing a feature id, which would
     * lose its low bits to a station channel's `Double` anyway.
     */
    private fun mines(
      ctx: GenContext,
      region: CellRegion,
      facts: List<SiteFacts>,
      params: HistoryParams,
      elevation: FloatLayer,
      seaLevel: Double
    ): List<SiteCandidate> {
      if (facts.isEmpty()) return emptyList()

      val out = ArrayList<SiteCandidate>()

      for (feature in ctx.features.query(region.toWorld())) {
        if (feature.kind != FeatureKind.ORE_DEPOSIT) continue
        val marker = feature as? PointMarker ?: continue

        val richness = runCatching { marker.attribute(DepositChannels.RICHNESS) }.getOrNull() ?: continue
        val depth = runCatching { marker.attribute(DepositChannels.DEPTH) }.getOrNull() ?: continue
        val type = runCatching { marker.attribute(DepositChannels.TYPE) }.getOrNull()?.toInt() ?: continue

        if (richness < params.mineRichness) continue
        if (depth > params.mineDepth) continue

        // Never underwater. An offshore orebody is a real thing and a medieval civilisation cannot work it.
        if (!isDryGround(elevation, marker.position, seaLevel, params.siteFreeboard)) continue

        // Somebody has to be near enough to have found it and to carry the ore away.
        val nearest = facts.minOf { it.position.distanceTo(marker.position) }
        if (nearest > params.mineRange) continue

        out.add(SiteCandidate(marker.position, richness, type))
      }

      return out.sortedByDescending { it.quality }.let { separate(it, params.siteSeparation, params.maxCandidates) }
    }

    /**
     * The deepest point of each cave system, as a place a hoard could be left.
     *
     * **The furthest station from the way in**, which is the whole rule and is worth stating as a rule: a hoard
     * is hidden by somebody who does not want it found, so it goes at the back. It also puts the treasure a
     * real walk from the entrance rather than in the first chamber, which is the difference between a cave
     * being a place and a cave being a container.
     *
     * One candidate per system, keyed by the system index the passages carry, so two hoards cannot end up in
     * the same cave by two different routes.
     */
    private fun caves(ctx: GenContext, region: CellRegion): List<SiteCandidate> {
      val features = ctx.features.query(region.toWorld())

      val mouths = HashMap<Int, MutableList<Vec2d>>()
      for (feature in features) {
        if (feature.kind != FeatureKind.CAVE_ENTRANCE) continue
        val marker = feature as? PointMarker ?: continue
        val system = runCatching { marker.attribute(CaveChannels.SYSTEM) }.getOrNull()?.toInt() ?: continue
        mouths.getOrPut(system) { ArrayList() }.add(marker.position)
      }
      if (mouths.isEmpty()) return emptyList()

      val best = HashMap<Int, SiteCandidate>()
      for (feature in features) {
        if (feature.kind != FeatureKind.CAVE_PASSAGE) continue
        val passage = feature as? MarkerFeature ?: continue
        val stations = passage.stations ?: continue
        val system = runCatching { stations.valueAt(stations.channel(CaveChannels.SYSTEM), 0) }
          .getOrNull()?.toInt() ?: continue
        val ways = mouths[system] ?: continue
        val floorChannel = runCatching { stations.channel(CaveChannels.FLOOR) }.getOrNull() ?: continue

        for (i in 0 until passage.centerline.vertexCount) {
          val at = passage.centerline.points[i]
          val fromDaylight = ways.minOf { it.distanceTo(at) }
          val current = best[system]
          if (current != null && current.quality >= fromDaylight) continue

          best[system] = SiteCandidate(
            position = at,
            quality = fromDaylight,
            detail = system,
            // On the floor, not in it. The hoard is a thing standing in the passage.
            elevation = stations.valueAt(floorChannel, i)
          )
        }
      }

      return best.values.sortedByDescending { it.quality }
    }

    /**
     * Remote, poor, high ground: where a religious house goes.
     *
     * Both halves of "remote *and* defensible" come from inputs that already exist. Low [LayerId.HABITABILITY]
     * is the poor half - a monastery on the best farmland in the province is a manor, not a monastery - and
     * height above the sea is the defensible half. The clearance test is the idiom `roadsideInns` already uses
     * to keep an inn out of a town.
     */
    private fun monasteries(
      region: CellRegion,
      facts: List<SiteFacts>,
      params: HistoryParams,
      elevation: FloatLayer,
      habitability: FloatLayer,
      waterLevel: FloatLayer,
      seaLevel: Double
    ): List<SiteCandidate> = scan(region, params) { position ->
      val ground = elevation.sampleBilinear(position.x, position.y)
      if (!isDryGround(elevation, position, seaLevel, params.siteFreeboard)) return@scan null
      if (!isClearOfStandingWater(waterLevel, region, position)) return@scan null

      // Far from anywhere. This is the definition of the site, not a tie-break, so it is a hard filter.
      if (facts.any { it.position.distanceTo(position) < params.monasteryClearance }) return@scan null

      val poverty = 1.0 - habitability.sampleBilinear(position.x, position.y).coerceIn(0.0, 1.0)
      val height = ((ground - seaLevel) / MONASTERY_REFERENCE_HEIGHT).coerceIn(0.0, 1.0)

      // A floor on each factor rather than a bare product, for the reason ClosedBasins records: a product of
      // sub-unit preferences is small almost everywhere, and scoring every real site at 0.07 makes the ranking
      // meaningless and sends every world to its single best candidate.
      SiteCandidate(position, (0.3 + 0.7 * poverty) * (0.3 + 0.7 * height))
    }

    /**
     * Saddles: a low point on a ridge, which is where a road crosses and therefore where a fort pays for itself.
     *
     * Deliberately its **own** measure rather than a call into `SettlementStage.passQuality`, and the reason is
     * layering rather than laziness - sibling stage packages may not call into one another, and the two want
     * different things anyway. That one biases *placement* towards a pass so a city ends up commanding it; this
     * locates ground a fort can sit on. They are allowed to disagree, and neither is derived from the other.
     *
     * A saddle is high ground with a low neighbour on two opposite sides and high ground on the other two: the
     * shape of a gap. Sampled at a stride, because a pass is a kilometre-scale feature and testing every cell
     * would find the same gap nine times.
     */
    private fun forts(
      region: CellRegion,
      facts: List<SiteFacts>,
      params: HistoryParams,
      elevation: FloatLayer,
      waterLevel: FloatLayer,
      seaLevel: Double
    ): List<SiteCandidate> = scan(region, params) { position ->
      val ground = elevation.sampleBilinear(position.x, position.y)
      if (!isDryGround(elevation, position, seaLevel, params.siteFreeboard)) return@scan null
      if (!isClearOfStandingWater(waterLevel, region, position)) return@scan null

      // Out of town, but not out in the wilderness - a frontier post guards a road somebody uses.
      val nearest = facts.minOf { it.position.distanceTo(position) }
      if (nearest < params.fortClearance || nearest > params.fortRange) return@scan null

      val step = params.saddleSpan
      val west = elevation.sampleBilinear(position.x - step, position.y)
      val east = elevation.sampleBilinear(position.x + step, position.y)
      val south = elevation.sampleBilinear(position.x, position.y - step)
      val north = elevation.sampleBilinear(position.x, position.y + step)

      // Two opposite shoulders above and two opposite approaches below, whichever axis they fall on.
      val eastWestGap = min(west, east) - ground
      val northSouthGap = min(north, south) - ground
      val shoulder = max(eastWestGap, northSouthGap)
      val through = -min(eastWestGap, northSouthGap)

      if (shoulder < params.saddleRelief || through < params.saddleRelief) return@scan null

      SiteCandidate(position, min(shoulder, through))
    }

    /**
     * Coastal high ground clear of any settlement: a headland with a light on it.
     *
     * The candidate must be *on land and near the sea*, which is a band rather than a threshold: a cell at zero
     * distance to the sea is the sea.
     */
    private fun lighthouses(
      region: CellRegion,
      facts: List<SiteFacts>,
      params: HistoryParams,
      elevation: FloatLayer,
      distanceToSea: FloatLayer,
      seaLevel: Double
    ): List<SiteCandidate> = scan(region, params) { position ->
      val ground = elevation.sampleBilinear(position.x, position.y)
      // A lower bar than the others on purpose: a light belongs on the rocks, and demanding the same freeboard
      // as a fort would move every one of them inland off the headland it exists to stand on.
      if (!isDryGround(elevation, position, seaLevel, params.lighthouseFreeboard)) return@scan null

      val toSea = distanceToSea.sampleBilinear(position.x, position.y)
      if (toSea > params.lighthouseRange) return@scan null

      // A light inside a town is a lamp. The clearance is what makes it a landmark on the approach.
      if (facts.any { it.position.distanceTo(position) < params.lighthouseClearance }) return@scan null

      // Prefer a headland: high for how close to the water it is, so the light carries.
      SiteCandidate(position, (ground - seaLevel) / max(1.0, toSea))
    }

    /**
     * Samples the world on a stride and keeps the best mutually separated candidates.
     *
     * A stride rather than every cell because all three scans look for kilometre-scale ground, and because this
     * runs once per world and the world can be sixteen million cells.
     */
    private inline fun scan(
      region: CellRegion,
      params: HistoryParams,
      score: (Vec2d) -> SiteCandidate?
    ): List<SiteCandidate> {
      val metres = region.resolution.metresPerCell
      val stride = max(1, (params.candidateStride / metres).toInt())
      val found = ArrayList<SiteCandidate>()

      var y = 0
      while (y < region.height) {
        var x = 0
        while (x < region.width) {
          val position = Vec2d((region.minX + x + 0.5) * metres, (region.minY + y + 0.5) * metres)
          score(position)?.let { found.add(it) }
          x += stride
        }
        y += stride
      }

      found.sortByDescending { it.quality }
      return separate(found, params.siteSeparation, params.maxCandidates)
    }

    /**
     * Greedy separation over a list already sorted best first.
     *
     * Without it a scan returns the same hilltop nine times over and the simulation founds nine monasteries in
     * one valley - the shape of bug that made a settlement's own occupancy push its civ under its expansion
     * threshold.
     */
    private fun separate(
      candidates: List<SiteCandidate>,
      separation: Double,
      limit: Int
    ): List<SiteCandidate> {
      val kept = ArrayList<SiteCandidate>()

      for (candidate in candidates) {
        if (kept.size >= limit) break
        if (kept.any { it.position.distanceTo(candidate.position) < separation }) continue
        kept.add(candidate)
      }

      return kept
    }

    /**
     * Whether a site's whole footprint is out of the water, not merely its centre.
     *
     * **Freeboard rather than a footprint scan, and the difference is the resolution.** `probe -Pon=monastery`
     * showed a cloister with a fifth of its garth under water: the centre passed `elevation > seaLevel`, and the
     * eighty-metre square around it did not. Sampling the corners would not have caught it either - the
     * elevation raster is a kilometre grid and a forty-metre structure sits well inside one cell, so every
     * sample within the footprint returns nearly the same interpolated value. The water comes from the *chunk
     * tier's* detail, which the world tier cannot see.
     *
     * So the guard is a height margin instead: require enough elevation above sea level that the fine-scale
     * detail cannot dip below it. That is the same shape of answer as `WorldHeightField`'s relief being bounded,
     * and it is a claim about the detail noise's amplitude rather than about any particular cell.
     */
    private fun isDryGround(
      elevation: FloatLayer,
      at: Vec2d,
      seaLevel: Double,
      freeboard: Double
    ): Boolean = elevation.sampleBilinear(at.x, at.y) - seaLevel >= freeboard

    /**
     * How lethal each biome is to somebody crossing it, for [wastes], or absent where a traveller simply walks on.
     *
     * A map rather than a `when` returning zero, because absence is the useful state here: the lookup *is* the
     * filter, so a biome that is not in this map is not waste and cannot hold a lost grave. Adding a biome
     * therefore does not silently make it deadly - the opposite of the exhaustiveness argument `SpawnHostility`
     * makes, because there the answer is a number every biome must have and here it is a membership.
     *
     * Deliberately **not** `SpawnHostility.of`, which is how hard the *monsters* are. This is how hard the
     * ground is to survive crossing, and the two genuinely differ: a volcanic field is the most dangerous place
     * in the world by monster level and is a few kilometres across, so nobody is lost *in transit* through one.
     * A desert is the opposite - mild by comparison and wide enough that people vanish in it.
     */
    private val WASTE_HARSHNESS: Map<Biome, Double> = mapOf(
      Biome.DESERT to 1.0,
      Biome.ICE_SHEET to 0.9,
      Biome.COLD_DESERT to 0.8,
      Biome.BADLANDS to 0.7
    )

    /**
     * Whether a cell and all eight of its neighbours are free of standing water.
     *
     * **Freeboard against sea level is not enough, because a lake is water too.** `probe -Pon=monastery` showed
     * a cloister with a fifth of its garth under water even after the freeboard went in, and the reason is that
     * [isDryGround] compares elevation to *sea* level: a lake sitting at five hundred metres is five hundred
     * metres of freeboard and still wet. `WATER_LEVEL` is the layer that knows about both, being NaN exactly
     * where there is no standing water.
     *
     * A full cell ring rather than the cell itself, because the shoreline crosses a cell: the site's own cell
     * can be dry while the water begins forty metres away, which is inside a monastery's precinct. One kilometre
     * of clearance is generous for a structure tens of metres across, and there are dozens of candidates, so
     * being strict here costs nothing.
     *
     * Applied to monasteries and forts and **not** to mines or lighthouses, deliberately. A mine goes where the
     * ore is and a lakeside adit is a real thing; a lighthouse belongs on the rocks, and this test would move
     * every one of them inland off the headland it exists to stand on.
     */
    private fun isClearOfStandingWater(waterLevel: FloatLayer, region: CellRegion, at: Vec2d): Boolean {
      val metres = region.resolution.metresPerCell
      val cellX = (at.x / metres).toInt()
      val cellY = (at.y / metres).toInt()

      for (dy in -1..1) {
        for (dx in -1..1) {
          if (!waterLevel[cellX + dx, cellY + dy].isNaN()) return false
        }
      }

      return true
    }

    /** Metres of relief above sea level at which the "high ground" term for a monastery saturates. */
    private const val MONASTERY_REFERENCE_HEIGHT = 1_200.0
  }
}
