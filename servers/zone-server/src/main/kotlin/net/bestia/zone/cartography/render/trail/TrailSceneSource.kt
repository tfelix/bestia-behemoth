package net.bestia.zone.cartography.render.trail

import net.bestia.worldgen.bio.Biome
import net.bestia.worldgen.civ.RoadClass
import net.bestia.worldgen.civ.SettlementTier
import net.bestia.worldgen.core.Chronicle
import net.bestia.worldgen.pipeline.GeneratedWorld
import net.bestia.worldgen.render.Viewport
import net.bestia.worldgen.vector.Aabb
import net.bestia.worldgen.vector.AreaFeature
import net.bestia.worldgen.vector.FeatureEvaluator
import net.bestia.worldgen.vector.FeatureKind
import net.bestia.worldgen.vector.FootprintFeature
import net.bestia.worldgen.vector.PointMarker
import net.bestia.worldgen.vector.PolylineFeature
import net.bestia.worldgen.vector.Profiles
import net.bestia.worldgen.vector.Vec2d
import net.bestia.worldgen.vector.VectorFeature
import net.bestia.worldgen.voxel.BlockType
import net.bestia.worldgen.voxel.SurfaceCover
import net.bestia.worldgen.voxel.SurfaceSampler
import net.bestia.zone.cartography.render.PlaceNames
import net.bestia.zone.cartography.render.trail.TrailScene.PoiKind
import net.bestia.zone.cartography.render.trail.TrailScene.SettlementKind
import net.bestia.zone.cartography.render.trail.TrailScene.WayKind
import kotlin.math.floor
import kotlin.math.hypot

/**
 * A [TrailScene] read off a generated world, for one view.
 *
 * Wherever the game already decides what a piece of ground is, the map asks the same function rather than
 * guessing from a raster: trees come from the vegetation scatter the chunk tier plants from, snow and sand
 * from the surface cover the materialiser caps columns with. A player who sees a wood edge on the map then
 * finds the trees end there.
 *
 * The ground is baked once per view, at the view's own resolution, because the cover rules need the height
 * and its slope at the same point, and evaluating vector features per call would pay for them several times.
 */
object TrailSceneSource {

  /** Heights are evaluated in blocks this many pixels across, each against the features that reach it. */
  private const val BLOCK_PIXELS = 32

  /**
   * Canopy share at which the vegetation's own cover counts as fully wooded.
   *
   * The style calls ground a forest above one half of this scale. Inside a generated wood the cover runs
   * at about 0.4 to 0.7, so without the rescale only the densest stands would be mapped.
   */
  private const val FULLY_WOODED_COVER = 0.6

  /** Sand is only asked for this close above the water: a beach is never higher. */
  private const val SHORE_BAND_METRES = 12.0

  /** A summit is the highest point within this radius, and stands this far above the lowest. */
  private const val PEAK_RADIUS_METRES = 1500.0
  private const val PEAK_PROMINENCE_METRES = 250.0

  /** The built-up area reaches this far past the outermost house. */
  private const val YARD_METRES = 40.0

  private val WETLANDS = setOf(Biome.SWAMP, Biome.BOG)

  fun of(world: GeneratedWorld, view: Viewport): TrailScene {
    val ground = Ground.bake(world, view)
    val features = world.world.features.query(view.bounds.expanded(view.metresPerPixel * 16))
    val chronicle = world.world.chronicle

    val houses = features.filterIsInstance<FootprintFeature>()
      .filter { it.kind == FeatureKind.BUILDING }
      .map { TrailScene.House(it.center, it.bearing, it.halfLength * 2, it.halfWidth * 2) }
    val buildings = houses.map { it.center }

    val settlements = features.filterIsInstance<PointMarker>()
      .filter { it.kind == FeatureKind.SETTLEMENT && PlaceNames.wasFounded(chronicle, it) }
      .mapNotNull { marker ->
        val tier = PlaceNames.tierOf(marker) ?: return@mapNotNull null
        // History can found a town and burn it again: then an ash ruin stands there and no house does.
        val houses = buildings.filter { it.distanceTo(marker.position) < reachOf(tier) }
        if (houses.isEmpty()) return@mapNotNull null
        TrailScene.Settlement(
          name = PlaceNames.nameOf(chronicle, marker) ?: return@mapNotNull null,
          center = marker.position,
          kind = if (tier == SettlementTier.CITY || tier == SettlementTier.TOWN) SettlementKind.CITY else SettlementKind.VILLAGE,
          radiusMetres = houses.maxOf { it.distanceTo(marker.position) } + YARD_METRES
        )
      }

    return TrailScene(
      seaLevel = world.config.seaLevel,
      elevation = ground.elevation::sample,
      treeDensity = ground.trees::sample,
      wetness = ground.wetness::sample,
      snow = ground.snow::sample,
      sand = ground.sand::sample,
      lakes = features.filterIsInstance<AreaFeature>()
        .filter { it.kind == FeatureKind.LAKE || it.kind == FeatureKind.OXBOW_LAKE }
        .map { TrailScene.Lake(null, it.ring.vertices) },
      rivers = features.filterIsInstance<PolylineFeature>()
        .filter { it.kind == FeatureKind.RIVER_CHANNEL }
        .map { river(it) },
      ways = features.filterIsInstance<PolylineFeature>().mapNotNull { way(it) },
      settlements = settlements,
      houses = houses,
      pois = sites(features, chronicle) + peaks(ground, view, world.config.seaLevel)
    )
  }

  private fun river(feature: PolylineFeature): TrailScene.River {
    val stations = feature.stations
    val width = stations.channel(Profiles.CHANNEL_WIDTH)
    return TrailScene.River(null, feature.centerline.points) { stations.sample(width, it.coerceIn(0.0, 1.0)) }
  }

  private fun way(feature: PolylineFeature): TrailScene.Way? {
    val kind = when (feature.kind) {
      FeatureKind.STREET -> WayKind.STREET
      FeatureKind.ROAD -> when (RoadClass.of(feature) ?: RoadClass.TRAIL) {
        RoadClass.COBBLED -> WayKind.MAJOR_ROAD
        RoadClass.DIRT_ROAD -> WayKind.MINOR_ROAD
        RoadClass.TRAIL -> WayKind.TRAIL
      }

      else -> return null
    }
    return TrailScene.Way(kind, feature.centerline.points)
  }

  private fun sites(features: List<VectorFeature>, chronicle: Chronicle): List<TrailScene.Poi> {
    return features.filterIsInstance<PointMarker>().mapNotNull { marker ->
      val kind = when (marker.kind) {
        FeatureKind.RUIN, FeatureKind.ASH_RUIN, FeatureKind.FORT -> PoiKind.RUIN
        FeatureKind.MONASTERY, FeatureKind.SHRINE, FeatureKind.SANCTUARY -> PoiKind.CHAPEL
        FeatureKind.ROADSIDE_INN -> PoiKind.HUT
        FeatureKind.LIGHTHOUSE -> PoiKind.VIEWPOINT
        else -> return@mapNotNull null
      }
      TrailScene.Poi(PlaceNames.nameOf(chronicle, marker), marker.position, kind)
    }
  }

  /** Summits: the highest baked point within [PEAK_RADIUS_METRES] that rises clear of its surroundings. */
  private fun peaks(ground: Ground, view: Viewport, seaLevel: Double): List<TrailScene.Poi> {
    val step = 10
    val radius = (PEAK_RADIUS_METRES / view.metresPerPixel).toInt()
    val peaks = ArrayList<TrailScene.Poi>()

    for (py in step / 2 until view.heightPx step step) {
      for (px in step / 2 until view.widthPx step step) {
        // Refine onto the highest pixel of this step cell before judging it.
        var best = px to py
        for (dy in -step / 2 until step / 2) for (dx in -step / 2 until step / 2) {
          if (ground.heightAtPixel(px + dx, py + dy) > ground.heightAtPixel(best.first, best.second)) best = (px + dx) to (py + dy)
        }
        val (bx, by) = best
        val top = ground.heightAtPixel(bx, by)
        if (top <= seaLevel) continue

        var isHighest = true
        var lowest = top
        var r = -radius
        while (r <= radius && isHighest) {
          var c = -radius
          while (c <= radius) {
            if (c * c + r * r <= radius * radius) {
              val e = ground.heightAtPixel(bx + c, by + r)
              if (e > top) {
                isHighest = false
                break
              }
              // Measured from the sea surface at most, or every knoll on a coast counts as a summit.
              if (e < lowest) lowest = maxOf(e, seaLevel)
            }
            c += 4
          }
          r += 4
        }

        if (isHighest && top - lowest >= PEAK_PROMINENCE_METRES && peaks.none { hypot(view.screenX(it.at.x) - bx, view.screenY(it.at.y) - by) < radius }) {
          peaks.add(TrailScene.Poi(null, Vec2d(view.worldX(bx), view.worldY(by)), PoiKind.PEAK))
        }
      }
    }
    return peaks
  }

  /** How far from its marker a settlement's houses may stand and still count as its own. */
  private fun reachOf(tier: SettlementTier): Double {
    return when (tier) {
      SettlementTier.CITY -> 1500.0
      SettlementTier.TOWN -> 1000.0
      SettlementTier.VILLAGE -> 600.0
      SettlementTier.HAMLET -> 350.0
    }
  }

  /** The view's ground on a grid one pixel apart, sampled bilinearly between pixel centres. */
  private class Ground(private val view: Viewport) {
    private val w = view.widthPx + 2 * MARGIN
    private val h = view.heightPx + 2 * MARGIN

    val elevation = Grid()
    val trees = Grid()
    val wetness = Grid()
    val snow = Grid()
    val sand = Grid()

    fun heightAtPixel(px: Int, py: Int): Double {
      return elevation.at(px + MARGIN, py + MARGIN)
    }

    inner class Grid {
      val values = FloatArray(w * h)

      fun at(gx: Int, gy: Int): Double {
        return values[gy.coerceIn(0, h - 1) * w + gx.coerceIn(0, w - 1)].toDouble()
      }

      fun sample(x: Double, y: Double): Double {
        val gx = (x - view.worldX(0)) / view.metresPerPixel + MARGIN
        val gy = (view.worldY(0) - y) / view.metresPerPixel + MARGIN
        val ix = floor(gx).toInt()
        val iy = floor(gy).toInt()
        val fx = gx - ix
        val fy = gy - iy
        val top = at(ix, iy) + (at(ix + 1, iy) - at(ix, iy)) * fx
        val bottom = at(ix, iy + 1) + (at(ix + 1, iy + 1) - at(ix, iy + 1)) * fx
        return top + (bottom - top) * fy
      }
    }

    private fun worldX(gx: Int): Double {
      return view.worldX(gx - MARGIN)
    }

    private fun worldY(gy: Int): Double {
      return view.worldY(gy - MARGIN)
    }

    companion object {
      /** Pixels baked beyond each edge, so slopes and blurs at the border read real ground. */
      const val MARGIN = 8

      fun bake(world: GeneratedWorld, view: Viewport): Ground {
        val ground = Ground(view)
        ground.bakeHeights(world)
        ground.bakeCover(world)
        return ground
      }
    }

    /** Base height plus every height-shaping feature, per block, the way the chunk tier builds a column. */
    private fun bakeHeights(world: GeneratedWorld) {
      val mpp = view.metresPerPixel
      for (by in 0 until h step BLOCK_PIXELS) {
        for (bx in 0 until w step BLOCK_PIXELS) {
          val minX = worldX(bx) - mpp
          val maxY = worldY(by) + mpp
          val maxX = worldX((bx + BLOCK_PIXELS).coerceAtMost(w) - 1) + mpp
          val minY = worldY((by + BLOCK_PIXELS).coerceAtMost(h) - 1) - mpp
          val evaluator = FeatureEvaluator(world.world.features.query(Aabb(minX, minY, maxX, maxY)))

          for (gy in by until (by + BLOCK_PIXELS).coerceAtMost(h)) {
            for (gx in bx until (bx + BLOCK_PIXELS).coerceAtMost(w)) {
              val x = worldX(gx)
              val y = worldY(gy)
              val base = world.base.heightAt(x, y)
              elevation.values[gy * w + gx] = (if (evaluator.isEmpty) base else evaluator.heightAt(x, y, base)).toFloat()
            }
          }
        }
      }
    }

    private fun bakeCover(world: GeneratedWorld) {
      val surface = world.materializer.surface
      val vegetation = world.materializer.vegetation
      val seaLevel = world.config.seaLevel
      val mpp = view.metresPerPixel

      for (gy in 0 until h) {
        for (gx in 0 until w) {
          val i = gy * w + gx
          val e = elevation.values[i].toDouble()
          if (e < seaLevel) continue

          val x = worldX(gx)
          val y = worldY(gy)
          val biome = surface.biomeAt(x, y)
          val temperature = surface.coverTemperatureAt(x, y)

          val cap = SurfaceCover.cap(biome, temperature, 0.0, false)
          snow.values[i] = if (cap == BlockType.SNOW || cap == BlockType.ICE) 1f else 0f
          wetness.values[i] = if (biome in WETLANDS) 1f else 0f
          trees.values[i] = (vegetation.coverAt(x, y) / FULLY_WOODED_COVER).coerceAtMost(1.0).toFloat()

          val aboveWater = e - surface.waterLevelAt(x, y)
          // The beach biome is kilometre cells wide; only its strip along the water is sand.
          val isShore = aboveWater < SHORE_BAND_METRES
          val isSand = biome == Biome.DESERT ||
            (isShore && (biome == Biome.BEACH || shoreIsSand(surface, x, y, aboveWater, gx, gy, mpp, temperature)))
          sand.values[i] = if (isSand) 1f else 0f
        }
      }
    }

    private fun shoreIsSand(
      surface: SurfaceSampler, x: Double, y: Double, aboveWater: Double,
      gx: Int, gy: Int, mpp: Double, temperature: Double
    ): Boolean {
      val dx = (elevation.at(gx + 1, gy) - elevation.at(gx - 1, gy)) / (2 * mpp)
      val dy = (elevation.at(gx, gy + 1) - elevation.at(gx, gy - 1)) / (2 * mpp)
      return surface.shoreCoverAt(x, y, aboveWater, hypot(dx, dy), temperature) == BlockType.SAND
    }
  }
}
