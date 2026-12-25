package net.bestia.zone.cartography.render.trail

import net.bestia.worldgen.fields.Noise
import net.bestia.worldgen.vector.Vec2d
import net.bestia.zone.cartography.render.trail.TrailScene.PoiKind
import net.bestia.zone.cartography.render.trail.TrailScene.SettlementKind
import net.bestia.zone.cartography.render.trail.TrailScene.WayKind
import java.util.stream.IntStream
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tan

/**
 * A hand-built 20 x 20 km stretch of country for iterating on [TrailStyle]: a coast in the south with a city on
 * a river mouth, a valley village, a snowy range in the east with a lake in a cirque, a lower ridge in the west,
 * two swamps, and roads and trails between them.
 *
 * The ground is baked once into 20 m rasters, so the renderer can sample it per pixel without paying for river
 * distances a million times. Centred on the world origin, y north.
 */
object SampleTrailScene {

  const val HALF_EXTENT = 10_000.0

  private const val CELL = 20.0
  private const val MARGIN = 600.0
  private const val SEED = 7L

  private val GRID = ((HALF_EXTENT + MARGIN) * 2 / CELL).toInt() + 1

  /** Points the acceptance checks probe, in world metres. */
  object Probes {
    val city = Vec2d(-1250.0, coastRoadY(-1250.0))
    val village = Vec2d(450.0, 500.0)
    val hamlet = Vec2d(-3300.0, 2350.0)
  }

  val scene: TrailScene by lazy { build() }

  private fun build(): TrailScene {
    val rhenna = meander(smooth(
      listOf(
        Vec2d(1650.0, 8050.0), Vec2d(1500.0, 7000.0), Vec2d(1050.0, 5700.0), Vec2d(1300.0, 4300.0),
        Vec2d(850.0, 2900.0), Vec2d(650.0, 1500.0), Vec2d(300.0, 250.0), Vec2d(-250.0, -1100.0),
        Vec2d(-950.0, -2500.0), Vec2d(-700.0, -3800.0), Vec2d(-1300.0, -5000.0), Vec2d(-1500.0, coastY(-1500.0) - 500.0)
      )
    ), 230.0, SEED + 41)
    val junction = rhenna[pointNearest(rhenna, Vec2d(400.0, 400.0))]
    val erlenbach = meander(smooth(
      listOf(Vec2d(-5300.0, 4300.0), Vec2d(-4300.0, 3100.0), Vec2d(-3000.0, 2300.0), Vec2d(-1600.0, 1300.0), Vec2d(-500.0, 800.0), junction)
    ), 120.0, SEED + 42)

    val ground = Ground(rhenna, erlenbach)
    ground.bake()

    val city = TrailScene.Settlement("Haldenport", Probes.city, SettlementKind.CITY, 1100.0)
    // On the east bank, between the river and the valley road, so the village has one bridge rather than three.
    val villageAlong = pointNearest(rhenna, Probes.village).toDouble() / (rhenna.size - 1)
    val village = TrailScene.Settlement("Tannwil", offsetAlong(rhenna, villageAlong, villageAlong, 170.0).first(), SettlementKind.VILLAGE, 420.0)
    val hamlet = TrailScene.Settlement("Erlen", Probes.hamlet, SettlementKind.VILLAGE, 300.0)

    val ways = Ways(ground, rhenna, erlenbach)

    return TrailScene(
      seaLevel = 0.0,
      elevation = ground.elevation::sample,
      treeDensity = ground.trees::sample,
      wetness = ground.wetness::sample,
      snow = ground.snow::sample,
      sand = ground.sand::sample,
      lakes = listOf(TrailScene.Lake("Blausee", ground.lakeOutline())),
      rivers = listOf(
        TrailScene.River.tapering("Rhenna", rhenna, 4.0, 45.0),
        TrailScene.River.tapering("Erlenbach", erlenbach, 3.0, 12.0)
      ),
      ways = ways.all(city, village, villageAlong),
      settlements = listOf(city, village, hamlet),
      pois = listOf(
        TrailScene.Poi("Graustock", ground.summitNear(4200.0, 6800.0), PoiKind.PEAK),
        TrailScene.Poi("Firnhorn", ground.summitNear(6400.0, 4200.0), PoiKind.PEAK),
        TrailScene.Poi("Eisgrat", ground.summitNear(3200.0, 9300.0), PoiKind.PEAK),
        TrailScene.Poi("Hohe Kanzel", ground.summitNear(-6000.0, 7000.0), PoiKind.PEAK),
        TrailScene.Poi("Schartenkopf", ground.summitNear(-3700.0, 5600.0), PoiKind.PEAK),
        TrailScene.Poi("Lindenkopf", ground.summitNear(-4500.0, -2600.0), PoiKind.PEAK),
        TrailScene.Poi("Kalter Sattel", PASS, PoiKind.PASS),
        TrailScene.Poi("Graustockhütte", HUT, PoiKind.HUT),
        TrailScene.Poi(null, ground.summitNear(-4500.0, -2600.0).let { Vec2d(it.x + 350.0, it.y - 250.0) }, PoiKind.VIEWPOINT),
        TrailScene.Poi("St. Ulrich", Vec2d(2300.0, 350.0), PoiKind.CHAPEL),
        TrailScene.Poi("Burg Halden", Vec2d(-2900.0, -3600.0), PoiKind.RUIN),
        TrailScene.Poi("Erlenquelle", Vec2d(-4700.0, 3700.0), PoiKind.SPRING),
      )
    )
  }

  /** Where the coast runs, as a northing per easting: a gentle swing with a bay at the river mouth. */
  fun coastY(x: Double): Double {
    return -6900.0 + 650.0 * sin(x / 2300.0 + 0.6) + 300.0 * sin(x / 870.0) + 700.0 * exp(-((x + 1500.0) / 1300.0).pow(2))
  }

  /** Where the coast road would run if no town bent it: a little inland, swinging with the shore. */
  private fun coastRoadY(x: Double): Double {
    return coastY(x) + 950.0 + 160.0 * sin(x / 1700.0)
  }

  /** The baked fields, sampled bilinearly. */
  private class Raster {
    val values = FloatArray(GRID * GRID)

    fun set(ix: Int, iy: Int, v: Double) {
      values[iy * GRID + ix] = v.toFloat()
    }

    fun at(ix: Int, iy: Int): Double {
      return values[iy.coerceIn(0, GRID - 1) * GRID + ix.coerceIn(0, GRID - 1)].toDouble()
    }

    fun sample(x: Double, y: Double): Double {
      val gx = (x + HALF_EXTENT + MARGIN) / CELL
      val gy = (y + HALF_EXTENT + MARGIN) / CELL
      val ix = floor(gx).toInt()
      val iy = floor(gy).toInt()
      val fx = gx - ix
      val fy = gy - iy
      val a = at(ix, iy) + (at(ix + 1, iy) - at(ix, iy)) * fx
      val b = at(ix, iy + 1) + (at(ix + 1, iy + 1) - at(ix, iy + 1)) * fx
      return a + (b - a) * fy
    }
  }

  private class Ground(val rhenna: List<Vec2d>, val erlenbach: List<Vec2d>) {
    val elevation = Raster()
    val trees = Raster()
    val wetness = Raster()
    val snow = Raster()
    val sand = Raster()

    fun bake() {
      val riverFloor = Raster()
      forEachRow { iy ->
        for (ix in 0 until GRID) {
          val x = worldOf(ix)
          val y = worldOf(iy)
          val (e, floor) = height(x, y)
          elevation.set(ix, iy, e)
          riverFloor.set(ix, iy, floor)
        }
      }

      forEachRow { iy ->
        for (ix in 0 until GRID) {
          val x = worldOf(ix)
          val y = worldOf(iy)
          val e = elevation.at(ix, iy)
          val slope = hypot(elevation.at(ix + 1, iy) - elevation.at(ix - 1, iy), elevation.at(ix, iy + 1) - elevation.at(ix, iy - 1)) / (2 * CELL)

          wetness.set(ix, iy, wet(x, y, e))
          trees.set(ix, iy, treeCover(x, y, e, slope, riverFloor.at(ix, iy), wetness.at(ix, iy)))
          snow.set(ix, iy, snowCover(x, y, e, slope))
          sand.set(ix, iy, sandCover(x, y, e, slope, wetness.at(ix, iy)))
        }
      }
    }

    /** Side by side, because a million river distances take 20 s on one core and a row only writes its own cells. */
    private fun forEachRow(bakeRow: (Int) -> Unit) {
      IntStream.range(0, GRID).parallel().forEach(bakeRow)
    }

    /** The highest baked point within 700 m: peaks are named where the ground actually tops out. */
    fun summitNear(x: Double, y: Double): Vec2d {
      var best = Vec2d(x, y)
      var bestE = -1e9
      var dy = -700.0
      while (dy <= 700.0) {
        var dx = -700.0
        while (dx <= 700.0) {
          if (dx * dx + dy * dy <= 700.0 * 700.0) {
            val e = elevation.sample(x + dx, y + dy)
            if (e > bestE) {
              bestE = e
              best = Vec2d(x + dx, y + dy)
            }
          }
          dx += CELL
        }
        dy += CELL
      }
      return best
    }

    fun lakeOutline(): List<Vec2d> {
      return (0 until 40).map {
        val t = it * 2 * PI / 40
        val r = 1.0 + 0.12 * sin(3 * t) + 0.06 * cos(5 * t)
        Vec2d(LAKE.x + cos(t) * LAKE_RX * r, LAKE.y + sin(t) * LAKE_RY * r)
      }
    }

    /** Ground height, and how much of it is a river's flat floor (1 on the floodplain, 0 up the slopes). */
    private fun height(x: Double, y: Double): Pair<Double, Double> {
      val d = y - coastY(x)
      var e = if (d < 0) d * 0.035 else 0.024 * d + smooth(0.0, 2200.0, d) * 260.0 * (0.5 + 0.5 * Noise.fbm(SEED, x / 2600.0, y / 2600.0, 4))

      e += mountains(x, y)
      e = hill(e, x, y, -4500.0, -2600.0, 520.0, 1100.0)
      e = hill(e, x, y, -2900.0, -3600.0, 160.0, 500.0)

      // Rivers last, so the valleys cut through whatever the hills built.
      var floor = 0.0
      val main = carve(e, x, y, rhenna, lakeLevel = LAKE_LEVEL, mouth = -2.0, floorFrom = 50.0, floorTo = 380.0)
      e = main.first
      floor = max(floor, main.second)
      val creekTop = 1420.0
      val creekEnd = elevationOfRiverAt(erlenbach.last())
      val creek = carve(e, x, y, erlenbach, lakeLevel = creekTop, mouth = creekEnd, floorFrom = 20.0, floorTo = 140.0)
      e = creek.first
      floor = max(floor, creek.second)

      e = lake(e, x, y)
      e = flatten(e, x, y, Probes.city, 1400.0, 3.0, 0.02)
      e = flatten(e, x, y, COAST_SWAMP, 1300.0, 1.5, 0.006)
      e = plateau(e, x, y, BOG, 650.0, 1380.0)
      return e to floor
    }

    private fun elevationOfRiverAt(p: Vec2d): Double {
      val along = nearestOnPolyline(rhenna, p.x, p.y)[1]
      return riverBed(along, LAKE_LEVEL, -2.0)
    }

    private fun mountains(x: Double, y: Double): Double {
      val warped = Noise.warp(SEED + 3, x / 3000.0, y / 3000.0, 0.35)
      val crests = Noise.ridged(SEED + 4, warped[0] * 1.4, warped[1] * 1.4, 5)

      val main = 1750.0 * gaussian(distanceToSegment(x, y, 2700.0, 10_800.0, 7800.0, 1700.0), 1650.0)
      val west = 1150.0 * gaussian(distanceToSegment(x, y, -9000.0, 8700.0, -3300.0, 5300.0), 1300.0)
      val peaks = listOf(
        doubleArrayOf(4200.0, 6800.0, 1100.0, 850.0),
        doubleArrayOf(6400.0, 4200.0, 950.0, 800.0),
        doubleArrayOf(3200.0, 9300.0, 750.0, 750.0),
        doubleArrayOf(-6000.0, 7000.0, 800.0, 800.0),
        doubleArrayOf(-3700.0, 5600.0, 600.0, 650.0),
      ).sumOf { (px, py, h, s) -> h * gaussian(hypot(x - px, y - py), s) }

      val massif = main + west + peaks
      return massif * (0.6 + 0.42 * crests)
    }

    private fun carve(
      e: Double, x: Double, y: Double, river: List<Vec2d>,
      lakeLevel: Double, mouth: Double, floorFrom: Double, floorTo: Double
    ): Pair<Double, Double> {
      val (distance, along) = nearestOnPolyline(river, x, y).let { it[0] to it[1] }
      val bed = riverBed(along, lakeLevel, mouth)
      if (e <= bed) return e to 0.0

      val floor = floorFrom + (floorTo - floorFrom) * along
      // Valley walls widen with the height they have to climb, so a deep valley is not a slot.
      val wall = 300.0 + (e - bed) * 1.15
      val t = smooth(floor, floor + wall, distance)
      return (bed + (e - bed) * t) to (1.0 - smooth(floor, floor + 120.0, distance))
    }

    private fun riverBed(along: Double, top: Double, mouth: Double): Double {
      return mouth + (top - mouth) * (1.0 - along).pow(1.7)
    }

    private fun lake(e: Double, x: Double, y: Double): Double {
      val r = hypot((x - LAKE.x) / LAKE_RX, (y - LAKE.y) / LAKE_RY)
      if (r < 1.15) return min(e, LAKE_LEVEL - 4.0)
      // A cirque: the ground climbs from the shore in a bowl rather than standing as a wall.
      val beyond = (r - 1.15) * LAKE_RX
      return min(e, LAKE_LEVEL + beyond * 0.75)
    }

    private fun hill(e: Double, x: Double, y: Double, cx: Double, cy: Double, height: Double, sigma: Double): Double {
      return e + height * gaussian(hypot(x - cx, y - cy), sigma) * (0.85 + 0.3 * Noise.fbm(SEED + 9, x / 700.0, y / 700.0, 3))
    }

    private fun flatten(e: Double, x: Double, y: Double, at: Vec2d, radius: Double, base: Double, rise: Double): Double {
      val d = hypot(x - at.x, y - at.y)
      if (d > radius || e < 0.0) return e
      val flat = base + d * rise
      return min(e, flat + (e - flat).coerceAtLeast(0.0) * smooth(radius * 0.6, radius, d))
    }

    private fun plateau(e: Double, x: Double, y: Double, at: Vec2d, radius: Double, level: Double): Double {
      val d = hypot(x - at.x, y - at.y)
      val t = smooth(radius * 0.5, radius * 1.6, d)
      return level + (e - level) * t
    }

    private fun wet(x: Double, y: Double, e: Double): Double {
      val ragged = 0.18 * Noise.fbm(SEED + 21, x / 400.0, y / 400.0, 3)
      val coastal = if (e < 14.0) gaussian(hypot((x - COAST_SWAMP.x) / 1.4, y - COAST_SWAMP.y), 650.0) else 0.0
      val bog = gaussian(hypot(x - BOG.x, y - BOG.y), 330.0)
      return (max(coastal, bog) * 1.25 + ragged).coerceIn(0.0, 1.0)
    }

    /**
     * Patchy woods with ragged, speckled density: the speckle is deliberate, so the style has to do the work of
     * deciding where scattered trees add up to a forest.
     */
    private fun treeCover(x: Double, y: Double, e: Double, slope: Double, riverFloor: Double, wet: Double): Double {
      if (e <= 2.0) return 0.0
      val patches = 0.48 + 0.75 * Noise.fbm(SEED + 11, x / 1900.0, y / 1900.0, 4)
      val speckle = 0.32 * Noise.value2d(SEED + 12, x / 45.0, y / 45.0)
      val belowTreeline = 1.0 - smooth(1750.0, 2050.0, e)
      val awayFromCoast = smooth(10.0, 60.0, e)
      val soil = 1.0 - smooth(0.85, 1.3, slope)
      val clearedByPeople = listOf(Probes.city to 2000.0, Probes.village to 800.0, Probes.hamlet to 600.0)
        .minOf { (at, r) -> smooth(r * 0.7, r, hypot(x - at.x, y - at.y)) }
      // Valley floors are meadow and field.
      val fields = 1.0 - riverFloor * 0.85
      val swampy = 1.0 - smooth(0.3, 0.55, wet)
      return ((patches + speckle) * belowTreeline * awayFromCoast * soil * clearedByPeople * fields * swampy).coerceIn(0.0, 1.0)
    }

    private fun snowCover(x: Double, y: Double, e: Double, slope: Double): Double {
      val line = SNOWLINE + 130.0 * Noise.fbm(SEED + 31, x / 800.0, y / 800.0, 3)
      val bySlope = (slope - 1.0).coerceAtLeast(0.0) * 1.8
      return (0.5 + (e - line) / 160.0 - bySlope).coerceIn(0.0, 1.0)
    }

    /** Beaches on the low, gentle shore, broken by noise and left out at the town and the swamp; one dune field. */
    private fun sandCover(x: Double, y: Double, e: Double, slope: Double, wet: Double): Double {
      if (e <= 0.0) return 0.0
      val lowShore = 1.0 - smooth(5.0, 8.0, e)
      val gentle = 1.0 - smooth(0.05, 0.12, slope)
      val broken = smooth(-0.25, 0.05, Noise.fbm(SEED + 51, x / 1500.0, y / 1500.0, 3))
      val town = smooth(1200.0, 1600.0, hypot(x - Probes.city.x, y - Probes.city.y))
      val beach = lowShore * gentle * broken * town * (1.0 - smooth(0.2, 0.4, wet))
      val dunes = gaussian(hypot((x - DUNES.x) / 1.8, y - DUNES.y), 260.0) * (1.0 - smooth(30.0, 60.0, e))
      return max(beach, dunes * 1.4).coerceIn(0.0, 1.0)
    }

    private fun worldOf(i: Int): Double {
      return i * CELL - HALF_EXTENT - MARGIN
    }
  }

  private class Ways(val ground: Ground, val rhenna: List<Vec2d>, val erlenbach: List<Vec2d>) {

    fun all(city: TrailScene.Settlement, village: TrailScene.Settlement, villageAlong: Double): List<TrailScene.Way> {
      val grid = CityGrid(city)
      val upValley = offsetAlong(rhenna, 0.12, 0.43, 200.0)
      val coastRoad = (-105..105).map { val x = it * 100.0; Vec2d(x, grid.straighten(x, coastRoadY(x))) }
      // Down the valley until the town, then in along the town's cross axis to the square on the coast road.
      val valleyRoad = offsetAlong(rhenna, 0.42, 0.97, 240.0)
        .takeWhile { hypot(it.x - city.center.x, it.y - city.center.y) > city.radiusMetres * 1.25 }
        // On the first cross street east of the river, so the road meets the square without running along the bank.
        .plus(listOf(grid.at(STREET_SPACING, city.radiusMetres * 0.9), grid.at(STREET_SPACING, 0.0)))

      return buildList {
        add(TrailScene.Way(WayKind.MAJOR_ROAD, coastRoad))
        add(TrailScene.Way(WayKind.MAJOR_ROAD, valleyRoad))
        addAll(streets(city))
        val erlenTrack = offsetAlong(erlenbach, 0.2, 0.98, -160.0)
        add(TrailScene.Way(WayKind.STREET, offsetAlong(rhenna, villageAlong - 0.015, villageAlong + 0.015, 170.0)))
        add(TrailScene.Way(WayKind.STREET, listOf(erlenTrack.last(), village.center)))
        add(TrailScene.Way(WayKind.STREET, smooth(listOf(Probes.hamlet + Vec2d(-250.0, -80.0), Probes.hamlet + Vec2d(240.0, 90.0)), 2)))

        add(TrailScene.Way(WayKind.MINOR_ROAD, erlenTrack))
        add(TrailScene.Way(WayKind.MINOR_ROAD, upValley))
        add(TrailScene.Way(WayKind.MINOR_ROAD, smooth(listOf(Probes.city + Vec2d(-500.0, 500.0), Vec2d(-3100.0, -3000.0), Vec2d(-5600.0, -3900.0), Vec2d(-10_500.0, -4300.0)))))
        add(TrailScene.Way(WayKind.MINOR_ROAD, smooth(listOf(village.center, Vec2d(1600.0, 650.0), Vec2d(2300.0, 350.0)))))

        val trailhead = upValley.first()
        add(TrailScene.Way(WayKind.TRAIL, switchbacks(trailhead, HUT, 7, 260.0)))
        add(TrailScene.Way(WayKind.TRAIL, switchbacks(HUT, ground.summitNear(4200.0, 6800.0), 5, 140.0)))
        add(TrailScene.Way(WayKind.TRAIL, switchbacks(HUT, PASS, 4, 180.0) + smooth(listOf(PASS, Vec2d(7200.0, 6200.0), Vec2d(10_500.0, 6600.0)))))
        add(TrailScene.Way(WayKind.TRAIL, smooth(offsetAlong(rhenna, 0.0, 0.13, -120.0) + listOf(trailhead))))
        add(TrailScene.Way(WayKind.TRAIL, switchbacks(Probes.hamlet, BOG + Vec2d(500.0, -300.0), 4, 220.0) +
          switchbacks(BOG + Vec2d(500.0, -300.0), ground.summitNear(-6000.0, 7000.0), 6, 200.0)))
        add(TrailScene.Way(WayKind.TRAIL, smooth(listOf(Probes.city + Vec2d(-700.0, -150.0), Vec2d(-2900.0, -3600.0), ground.summitNear(-4500.0, -2600.0)))))
        add(TrailScene.Way(WayKind.TRAIL, switchbacks(Probes.hamlet, ground.summitNear(-3700.0, 5600.0), 6, 180.0)))
      }
    }

    /**
     * A street grid laid along the coast road at the town square, so the road is the town's high street and
     * every street meets it square. The line on the high street itself is the road, so the grid leaves it out.
     */
    private fun streets(city: TrailScene.Settlement): List<TrailScene.Way> {
      val grid = CityGrid(city)
      val streets = ArrayList<TrailScene.Way>()
      val reach = city.radiusMetres * 0.9

      for (alongTheRoad in listOf(true, false)) {
        for (k in -5..5) {
          if (alongTheRoad && k == 0) continue
          val offset = k * STREET_SPACING
          if (abs(offset) > reach) continue
          val half = sqrt((reach * reach - offset * offset).coerceAtLeast(0.0))
          var current = ArrayList<Vec2d>()
          var s = -half
          while (s <= half) {
            val p = if (alongTheRoad) grid.at(s, offset) else grid.at(offset, s)
            if (p.y > coastY(p.x) + 60.0) {
              current.add(p)
            } else if (current.size > 1) {
              streets.add(TrailScene.Way(WayKind.STREET, current))
              current = ArrayList()
            } else {
              current.clear()
            }
            s += 50.0
          }
          if (current.size > 1) streets.add(TrailScene.Way(WayKind.STREET, current))
        }
      }
      // The river takes one line of the grid through the town; a street there would run in the water.
      return streets.filterNot { runsAlongTheRiver(it.points) }
    }

    private fun runsAlongTheRiver(points: List<Vec2d>): Boolean {
      val onTheBank = points.count { nearestOnPolyline(rhenna, it.x, it.y)[0] < 90.0 }
      return onTheBank > points.size * 0.3
    }
  }

  /** The town's own frame: x along the high street, y across it, origin at the square. */
  private class CityGrid(val city: TrailScene.Settlement) {
    private val heading = atan2(coastRoadY(city.center.x + 50.0) - coastRoadY(city.center.x - 50.0), 100.0)

    fun at(along: Double, across: Double): Vec2d {
      return Vec2d(
        city.center.x + cos(heading) * along - sin(heading) * across,
        city.center.y + sin(heading) * along + cos(heading) * across
      )
    }

    /** The coast road pulled onto the high street inside the town, blending back to its own course outside. */
    fun straighten(x: Double, y: Double): Double {
      val highStreet = city.center.y + tan(heading) * (x - city.center.x)
      val inTown = 1.0 - smooth(city.radiusMetres * 0.6, city.radiusMetres * 1.3, abs(x - city.center.x))
      return y + (highStreet - y) * inTown
    }
  }

  private const val STREET_SPACING = 230.0

  private val LAKE = Vec2d(1700.0, 8450.0)
  private const val LAKE_RX = 380.0
  private const val LAKE_RY = 260.0
  private const val LAKE_LEVEL = 2140.0
  private const val SNOWLINE = 2520.0
  private val COAST_SWAMP = Vec2d(900.0, coastY(900.0) + 520.0)
  private val BOG = Vec2d(-5000.0, 3950.0)
  private val DUNES = Vec2d(6900.0, coastY(6900.0) + 380.0)

  private val HUT = Vec2d(2900.0, 6150.0)
  private val PASS = Vec2d(5300.0, 5550.0)

  /** A path up a slope in [turns] zigzags of [swing] metres either side of the straight line. */
  private fun switchbacks(from: Vec2d, to: Vec2d, turns: Int, swing: Double): List<Vec2d> {
    val dx = to.x - from.x
    val dy = to.y - from.y
    val length = hypot(dx, dy)
    val nx = -dy / length
    val ny = dx / length
    val points = ArrayList<Vec2d>()
    val steps = turns * 2
    for (k in 0..steps) {
      val t = k.toDouble() / steps
      val side = if (k == 0 || k == steps) 0.0 else if (k % 2 == 0) -1.0 else 1.0
      points.add(Vec2d(from.x + dx * t + nx * swing * side, from.y + dy * t + ny * swing * side))
    }
    // Two rounds only: hairpins should stay tight, just not cornered like a ruler drawing.
    return smooth(points, rounds = 2)
  }

  /** The stretch of [line] between two fractions of its length, moved [offset] metres to its left. */
  private fun offsetAlong(line: List<Vec2d>, fromAlong: Double, toAlong: Double, offset: Double): List<Vec2d> {
    val from = (fromAlong * (line.size - 1)).toInt().coerceIn(0, line.size - 2)
    val to = (toAlong * (line.size - 1)).toInt().coerceIn(from + 1, line.size - 1)
    return (from..to).map { k ->
      val a = line[(k - 1).coerceAtLeast(0)]
      val b = line[(k + 1).coerceAtMost(line.size - 1)]
      val length = hypot(b.x - a.x, b.y - a.y)
      Vec2d(line[k].x - (b.y - a.y) / length * offset, line[k].y + (b.x - a.x) / length * offset)
    }
  }

  /** Swings a course from side to side, ends held still, so a river wanders instead of running ruler-straight. */
  private fun meander(line: List<Vec2d>, amplitude: Double, seed: Long): List<Vec2d> {
    var travelled = 0.0
    return line.mapIndexed { k, p ->
      if (k > 0) travelled += hypot(p.x - line[k - 1].x, p.y - line[k - 1].y)
      val a = line[(k - 1).coerceAtLeast(0)]
      val b = line[(k + 1).coerceAtMost(line.size - 1)]
      val length = hypot(b.x - a.x, b.y - a.y)
      // Held longer at the mouth, so the river keeps the course the town's streets were laid around.
      val fade = smooth(0.0, 0.08, k.toDouble() / line.size) * smooth(0.0, 0.18, 1.0 - k.toDouble() / line.size)
      val swing = amplitude * fade * Noise.fbm(seed, travelled / 900.0, 0.5, 3)
      Vec2d(p.x - (b.y - a.y) / length * swing, p.y + (b.x - a.x) / length * swing)
    }
  }

  /** Chaikin corner cutting, so hand-placed control points become a curving course. */
  private fun smooth(points: List<Vec2d>, rounds: Int = 4): List<Vec2d> {
    var current = points
    repeat(rounds) {
      val next = ArrayList<Vec2d>()
      next.add(current.first())
      for (k in 0 until current.size - 1) {
        val a = current[k]
        val b = current[k + 1]
        next.add(Vec2d(a.x * 0.75 + b.x * 0.25, a.y * 0.75 + b.y * 0.25))
        next.add(Vec2d(a.x * 0.25 + b.x * 0.75, a.y * 0.25 + b.y * 0.75))
      }
      next.add(current.last())
      current = next
    }
    return current
  }

  private fun pointNearest(line: List<Vec2d>, to: Vec2d): Int {
    return line.indices.minBy { hypot(line[it].x - to.x, line[it].y - to.y) }
  }

  /** Distance to a polyline and the fraction of its length at the nearest point. */
  private fun nearestOnPolyline(line: List<Vec2d>, x: Double, y: Double): DoubleArray {
    var total = 0.0
    var best = Double.MAX_VALUE
    var bestAt = 0.0
    for (k in 0 until line.size - 1) {
      val a = line[k]
      val b = line[k + 1]
      val sx = b.x - a.x
      val sy = b.y - a.y
      val len2 = sx * sx + sy * sy
      val t = if (len2 == 0.0) 0.0 else (((x - a.x) * sx + (y - a.y) * sy) / len2).coerceIn(0.0, 1.0)
      val d = hypot(x - (a.x + sx * t), y - (a.y + sy * t))
      val len = sqrt(len2)
      if (d < best) {
        best = d
        bestAt = total + t * len
      }
      total += len
    }
    return doubleArrayOf(best, bestAt / total)
  }

  private fun distanceToSegment(x: Double, y: Double, ax: Double, ay: Double, bx: Double, by: Double): Double {
    val sx = bx - ax
    val sy = by - ay
    val t = (((x - ax) * sx + (y - ay) * sy) / (sx * sx + sy * sy)).coerceIn(0.0, 1.0)
    return hypot(x - (ax + sx * t), y - (ay + sy * t))
  }

  private fun gaussian(distance: Double, sigma: Double): Double {
    return exp(-(distance * distance) / (2 * sigma * sigma))
  }

  private fun smooth(from: Double, to: Double, value: Double): Double {
    val t = ((value - from) / (to - from)).coerceIn(0.0, 1.0)
    return t * t * (3.0 - 2.0 * t)
  }
}
