package net.bestia.worldgen.atonement

import net.bestia.worldgen.bio.Biome
import net.bestia.worldgen.bio.BiomeStage
import net.bestia.worldgen.civ.SettlementChannels
import net.bestia.worldgen.civ.SettlementSpawnPoints
import net.bestia.worldgen.civ.SettlementStage
import net.bestia.worldgen.core.CellRegion
import net.bestia.worldgen.core.FeatureIds
import net.bestia.worldgen.core.GenContext
import net.bestia.worldgen.core.GenRng
import net.bestia.worldgen.core.LayerId
import net.bestia.worldgen.core.Resolution
import net.bestia.worldgen.core.Stage
import net.bestia.worldgen.core.StageId
import net.bestia.worldgen.core.StageOutput
import net.bestia.worldgen.core.StageResult
import net.bestia.worldgen.core.StageScale
import net.bestia.worldgen.fields.DistanceTransform
import net.bestia.worldgen.geo.GlacialStage
import net.bestia.worldgen.history.HistoryChannels
import net.bestia.worldgen.history.HistoryStage
import net.bestia.worldgen.hydro.HydrologyStage
import net.bestia.worldgen.karst.CaveStage
import net.bestia.worldgen.poi.PoiStage
import net.bestia.worldgen.stronghold.EmpyriteSeedStage
import net.bestia.worldgen.vector.FeatureKind
import net.bestia.worldgen.vector.PointMarker
import net.bestia.worldgen.vector.PolylineFeature
import net.bestia.worldgen.vector.StationTable
import net.bestia.worldgen.vector.Vec2d
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.max

/**
 * The Shrines of Atonement: where a master with a heavy honor debt can buy it off.
 *
 * They stand as far from every settlement as the reachable land allows, so the walk there is part of the price.
 * See the PvP page in bestia-docs.
 */
class AtonementShrineStage(
  override val resolution: Resolution = Resolution.KILOMETRE,
  private val params: AtonementShrineParams = AtonementShrineParams()
) : Stage {

  override val id = ID

  override val version = 1

  override val paramsVersion get() = params.digest().value

  override val dependencies = listOf(
    GlacialStage.ID,
    HydrologyStage.ID,
    BiomeStage.ID,
    CaveStage.ID,
    SettlementStage.ID,
    HistoryStage.ID,
    PoiStage.ID,
    EmpyriteSeedStage.ID
  )

  override val scale = StageScale.WORLD

  override val outputs = listOf(StageOutput.Vector(FeatureKind.ATONEMENT_SHRINE))

  override fun generate(ctx: GenContext, region: CellRegion): StageResult {
    val works = Works.read(ctx, region)
    if (works.standing.isEmpty()) return StageResult(features = emptyList())

    val ranked = Ground(ctx, region, params, works).candidates()
      .sortedWith(compareByDescending<Candidate> { it.remoteness }.thenBy { it.tieBreak })

    return StageResult(features = markersFor(chooseSpread(ranked, works), works))
  }

  /**
   * The most remote candidates, spaced apart. Four shrines outrank their spacing, so a world too small for the
   * full spacing gets them closer together rather than fewer of them. `ResourceStage.guarantee` makes the same
   * trade for ore.
   */
  private fun chooseSpread(ranked: List<Candidate>, works: Works): List<Candidate> {
    var spacing = params.shrineSpacing
    while (true) {
      val chosen = chooseAt(ranked, works, spacing)
      if (chosen.size == params.count || spacing / 2 < params.minShrineSpacing) return chosen
      spacing /= 2
    }
  }

  private fun chooseAt(ranked: List<Candidate>, works: Works, spacing: Double): List<Candidate> {
    val chosen = ArrayList<Candidate>()
    for (candidate in ranked) {
      if (chosen.size == params.count) break
      if (chosen.any { it.at.distanceTo(candidate.at) < spacing }) continue
      // Last, because it walks every site and every road segment.
      if (!works.isClearOfBuiltThings(candidate.at, params)) continue
      chosen.add(candidate)
    }
    return chosen
  }

  private fun markersFor(chosen: List<Candidate>, works: Works): List<PointMarker> {
    val nextId = FeatureIds.allocator(id)
    return chosen.mapIndexed { index, candidate ->
      PointMarker(
        id = nextId(),
        kind = FeatureKind.ATONEMENT_SHRINE,
        position = candidate.at,
        attributes = StationTable.Builder(stationCount = 1)
          .channel(AtonementShrineChannels.INDEX) { index.toDouble() }
          .channel(AtonementShrineChannels.REMOTENESS) { works.distanceToNearestSettlement(candidate.at) }
          .channel(AtonementShrineChannels.RADIUS) { params.radius }
          .build()
      )
    }
  }

  /** [remoteness] is the raster's cell-to-cell answer, which is all the ranking needs. */
  private class Candidate(val at: Vec2d, val remoteness: Double, val tieBreak: Long)

  /** What the rasters can answer: which cells a pilgrim can walk to, and how far each is from everybody. */
  private class Ground(
    private val ctx: GenContext,
    private val region: CellRegion,
    private val params: AtonementShrineParams,
    private val works: Works
  ) {

    private val metres = region.resolution.metresPerCell
    private val elevation = ctx.layers.float(LayerId.ELEVATION)
    private val waterLevel = ctx.layers.float(LayerId.WATER_LEVEL)
    private val biome = ctx.layers.int(LayerId.BIOME)
    private val seaLevel = ctx.config.seaLevel

    fun candidates(): List<Candidate> {
      val reachable = landReachableFromAnyone()
      val remoteness = DistanceTransform.euclideanMetres(region.width, region.height, metres) { x, y ->
        works.settlementCells.contains(cellIndex(x, y))
      }

      val out = ArrayList<Candidate>()
      // One cell in from the border, so the 3x3 water test never reads a clamped neighbour.
      for (y in 1 until region.height - 1) for (x in 1 until region.width - 1) {
        if (!reachable[cellIndex(x, y)]) continue
        val at = centreOf(x, y)
        if (!isDryAndGentle(x, y) || !works.isClearOfHomes(at, params)) continue
        val tieBreak = GenRng.hash(ctx.seed, PICK_SALT, x.toLong(), y.toLong())
        out.add(Candidate(at, remoteness.data[cellIndex(x, y)], tieBreak))
      }
      return out
    }

    /** Land a standing settlement's people can walk to without crossing open water. */
    private fun landReachableFromAnyone(): BooleanArray {
      val reachable = BooleanArray(region.width * region.height)
      val queue = ArrayDeque<Int>()
      for (cell in works.standingCells) {
        if (isLand(cell % region.width, cell / region.width) && !reachable[cell]) {
          reachable[cell] = true
          queue.add(cell)
        }
      }

      while (queue.isNotEmpty()) {
        val cell = queue.removeFirst()
        val x = cell % region.width
        val y = cell / region.width
        for ((nx, ny) in listOf(x - 1 to y, x + 1 to y, x to y - 1, x to y + 1)) {
          if (nx !in 0 until region.width || ny !in 0 until region.height) continue
          val next = cellIndex(nx, ny)
          if (reachable[next] || !isLand(nx, ny)) continue
          reachable[next] = true
          queue.add(next)
        }
      }
      return reachable
    }

    private fun isLand(x: Int, y: Int): Boolean {
      val cx = region.minX + x
      val cy = region.minY + y
      return !Biome.entries[biome[cx, cy]].isWater && elevation[cx, cy] > seaLevel
    }

    private fun isDryAndGentle(x: Int, y: Int): Boolean {
      val cx = region.minX + x
      val cy = region.minY + y
      val here = elevation[cx, cy]
      if (here - seaLevel < params.freeboard) return false
      // The whole ring of cells: a shoreline can cross the shrine's own cell. See `PoiStage`.
      for (dy in -1..1) for (dx in -1..1) if (!waterLevel[cx + dx, cy + dy].isNaN()) return false

      var steepest = 0.0
      for ((dx, dy) in NEIGHBOURS) steepest = max(steepest, abs(elevation[cx + dx, cy + dy] - here) / metres)
      return steepest <= params.maxSlope
    }

    private fun cellIndex(x: Int, y: Int): Int {
      return y * region.width + x
    }

    private fun centreOf(x: Int, y: Int): Vec2d {
      return Vec2d((region.minX + x + 0.5) * metres, (region.minY + y + 0.5) * metres)
    }

    companion object {
      private val NEIGHBOURS = listOf(-1 to 0, 1 to 0, 0 to -1, 0 to 1)
    }
  }

  /** Everything already on the ground that a shrine keeps away from. */
  private class Works(
    private val region: CellRegion,
    private val settlements: List<PointMarker>,
    private val history: Map<Int, PointMarker>,
    private val sites: List<Vec2d>,
    private val caveMouths: List<Vec2d>,
    private val pois: List<Vec2d>,
    private val seeds: List<Vec2d>,
    private val roads: List<PolylineFeature>
  ) {

    val standing: List<PointMarker> = settlements.filter { isStanding(indexOf(it)) }

    /** Region-local cell of every settlement, standing or ruined: remoteness counts ruins too. */
    val settlementCells: Set<Int> = settlements.mapNotNull { cellOf(it.position) }.toHashSet()

    val standingCells: List<Int> = standing.mapNotNull { cellOf(it.position) }

    /** The settlements new masters arrive at, which carry a ward stone. The same answer `SpawnerStage` uses. */
    private val homes: List<Vec2d> by lazy {
      val byIndex = standing.associateBy { indexOf(it) }
      val populations = byIndex.keys.associateWith { history.getValue(it).attribute(HistoryChannels.POPULATION).toInt() }
      SettlementSpawnPoints.homeCandidateIndices(populations).mapNotNull { byIndex[it]?.position }
    }

    fun isClearOfHomes(at: Vec2d, params: AtonementShrineParams): Boolean {
      return homes.none { it.distanceTo(at) < params.homeClearance }
    }

    fun isClearOfBuiltThings(at: Vec2d, params: AtonementShrineParams): Boolean {
      if (sites.any { it.distanceTo(at) < params.siteClearance }) return false
      if (caveMouths.any { it.distanceTo(at) < params.caveClearance }) return false
      if (pois.any { it.distanceTo(at) < params.poiClearance }) return false
      if (seeds.any { it.distanceTo(at) < params.seedClearance }) return false
      return roads.none { it.centerline.project(at).distance < params.roadClearance }
    }

    fun distanceToNearestSettlement(at: Vec2d): Double {
      return settlements.minOf { it.position.distanceTo(at) }
    }

    private fun cellOf(position: Vec2d): Int? {
      val metres = region.resolution.metresPerCell
      val x = floor(position.x / metres).toInt() - region.minX
      val y = floor(position.y / metres).toInt() - region.minY
      if (x !in 0 until region.width || y !in 0 until region.height) return null
      return y * region.width + x
    }

    private fun isStanding(index: Int): Boolean {
      val past = history[index] ?: return false
      return past.attribute(HistoryChannels.FOUNDED_YEAR).toInt() != 0 &&
        past.attribute(HistoryChannels.ABANDONED_YEAR).toInt() == 0
    }

    private fun indexOf(settlement: PointMarker): Int {
      return settlement.attribute(SettlementChannels.INDEX).toInt()
    }

    companion object {

      /** The history sites that lay voxels on the ground, as `PoiStage` lists them. */
      private val SITE_KINDS = setOf(
        FeatureKind.RUIN,
        FeatureKind.ASH_RUIN,
        FeatureKind.BATTLEFIELD,
        FeatureKind.MONUMENT,
        FeatureKind.TOMB,
        FeatureKind.MINE,
        FeatureKind.MONASTERY,
        FeatureKind.FORT,
        FeatureKind.LIGHTHOUSE,
        FeatureKind.SHRINE,
        FeatureKind.SANCTUARY,
        FeatureKind.SEAL,
        FeatureKind.LAIR,
        FeatureKind.WOUND
      )

      fun read(ctx: GenContext, region: CellRegion): Works {
        val settlements = ArrayList<PointMarker>()
        val history = HashMap<Int, PointMarker>()
        val sites = ArrayList<Vec2d>()
        val caveMouths = ArrayList<Vec2d>()
        val pois = ArrayList<Vec2d>()
        val seeds = ArrayList<Vec2d>()
        val roads = ArrayList<PolylineFeature>()

        for (feature in ctx.features.query(region.toWorld())) {
          when (feature.kind) {
            FeatureKind.SETTLEMENT -> (feature as? PointMarker)?.let { settlements.add(it) }
            FeatureKind.SETTLEMENT_HISTORY ->
              (feature as? PointMarker)?.let { history[it.attribute(HistoryChannels.INDEX).toInt()] = it }
            FeatureKind.CAVE_ENTRANCE -> (feature as? PointMarker)?.let { caveMouths.add(it.position) }
            FeatureKind.POI -> (feature as? PointMarker)?.let { pois.add(it.position) }
            FeatureKind.EMPYRITE_SEED -> (feature as? PointMarker)?.let { seeds.add(it.position) }
            FeatureKind.ROAD -> (feature as? PolylineFeature)?.let { roads.add(it) }
            in SITE_KINDS -> (feature as? PointMarker)?.let { sites.add(it.position) }
            else -> {}
          }
        }

        return Works(region, settlements, history, sites, caveMouths, pois, seeds, roads)
      }
    }
  }

  companion object {

    val ID = StageId("atonement_shrines")

    private const val PICK_SALT = 0x41544F4E45L
  }
}
