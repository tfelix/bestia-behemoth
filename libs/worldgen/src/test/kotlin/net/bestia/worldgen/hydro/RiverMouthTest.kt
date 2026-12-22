package net.bestia.worldgen.hydro

import net.bestia.worldgen.core.IntLayer
import net.bestia.worldgen.core.LayerId
import net.bestia.worldgen.pipeline.StandardWorld
import net.bestia.worldgen.pipeline.TestWorlds
import net.bestia.worldgen.vector.Aabb
import net.bestia.worldgen.vector.FeatureEvaluator
import net.bestia.worldgen.vector.FeatureId
import net.bestia.worldgen.vector.FeatureKind
import net.bestia.worldgen.vector.PolylineFeature
import net.bestia.worldgen.vector.Profiles
import net.bestia.worldgen.vector.Vec2d
import kotlin.math.PI
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * Where a river stops when it reaches the sea.
 *
 * Measured against the ground the chunks build - base heightfield and every height feature - with the river's own
 * channel left out, because that is the ground the player sees the river run into the sea across. Two ways of
 * getting it wrong, both seen on this world:
 *
 * - A reach carries the ocean cell it drains into, so a channel left as routing produced it runs on over the sea,
 *   a median 600 m and up to 1.3 km of it, before `HydrologyStage` began cutting the mouth back.
 * - Cut at the *kilometre* surface's shoreline instead, 21 of 34 mouths stopped more than 50 m short of the water,
 *   median 100 m and up to 410 m: the chunks lift that surface plus metres of detail, which on a coastal shelf
 *   moves the shore by hundreds of metres. Four more stopped behind a delta `AlluviumStage` piled in front of them.
 *
 * Against a real world rather than a synthetic reach, because both are disagreements between two surfaces, and a
 * fixture would have to pick one of them and so could not show the gap at all.
 */
class RiverMouthTest {

  private val world by lazy {
    TestWorlds.get(
      StandardWorld.demoConfig(seed = 11753242L).copy(widthCells = 128, heightCells = 128)
    )
  }

  private val seaLevel by lazy { world.world.config.seaLevel }

  private val lakeId by lazy { world.world.layers[LayerId.LAKE_ID] as IntLayer }

  private val rivers by lazy {
    world.world.features.all()
      .filter { it.kind == FeatureKind.RIVER_CHANNEL }
      .filterIsInstance<PolylineFeature>()
  }

  /**
   * Rivers that end in the sea: not on another river, which is a confluence, and not in a lake.
   *
   * A river feature carries no "ends in the sea" flag, so this reads it off the geometry the way a player would.
   */
  private val seaMouths by lazy {
    rivers.filter { river ->
      val mouth = river.centerline.points.last()
      lakeId.sampleNearest(mouth.x, mouth.y) == 0 &&
          rivers.none { other -> other !== river && other.centerline.project(mouth).distance < JOIN_DISTANCE }
    }
  }

  /** The finished ground at a point, without the channel of [river] itself. */
  private fun groundWithout(river: FeatureId, at: Vec2d): Double {
    val nearby = world.world.features.query(Aabb(at.x, at.y, at.x, at.y)).filter { it.id != river }
    return FeatureEvaluator(nearby).heightAt(at.x, at.y, world.base.heightAt(at.x, at.y))
  }

  /**
   * Metres from the mouth of [river] to the first ground under the sea, in any direction ahead of it; null if none
   * within reach. Not only straight on: a winding river can meet the shore in a bend.
   */
  private fun gapToTheSea(river: PolylineFeature): Double? {
    val points = river.centerline.points
    val mouth = points.last()
    val heading = (mouth - points[points.size - 2]).normalized()

    var s = 0.0
    while (s <= MAX_GAP_SEARCHED) {
      if (AHEAD.any { groundWithout(river.id, mouth + heading.rotated(it) * s) < seaLevel }) return s
      s += GAP_STEP
    }
    return null
  }

  @Test
  fun `the world this is pinned to actually has rivers reaching the sea`() {
    // Every assertion below iterates the mouths, so an empty list passes them all vacuously.
    assertTrue(
      seaMouths.size >= 10,
      "only ${seaMouths.size} of ${rivers.size} rivers end in the sea, so this world no longer exercises the mouth"
    )
  }

  @Test
  fun `a river runs on into the sea rather than stopping on the shore`() {
    for (river in seaMouths) {
      val gap = gapToTheSea(river)
      assertTrue(
        gap != null && gap <= MAX_GAP,
        "${river.id} ends ${gap?.let { "%.0f m".format(it) } ?: "more than $MAX_GAP_SEARCHED m"} short of the sea " +
            "at ${river.centerline.points.last()}"
      )
    }
  }

  @Test
  fun `a river stops at the shoreline rather than running on over the sea`() {
    for (river in seaMouths) {
      val mouth = river.centerline.points.last()
      val depth = seaLevel - groundWithout(river.id, mouth)
      assertTrue(depth <= TOLERANCE, "${river.id} ends under %.1f m of sea at $mouth".format(depth))
    }
  }

  @Test
  fun `a cut mouth reads its bed from where it was cut, not from the end of the reach`() {
    // The station tables stay indexed by position along the *untrimmed* reach, so a cut river takes its bed
    // from the point the shoreline cut it. Index them by the shortened length instead and every mouth
    // inherits the depth of the ocean cell the reach drained into - which on this world reached 360 m.
    val shallow = rivers.count { river ->
      val bed = river.stations.channel(Profiles.CHANNEL_BED_ELEVATION)
      seaLevel - river.stations.valueAt(bed, river.stations.stationCount - 1) < NEAR_SEA_LEVEL_BED
    }

    assertTrue(
      shallow * 2 >= rivers.size,
      "only $shallow of ${rivers.size} rivers reach their mouth with a bed near sea level"
    )
  }

  companion object {

    /** Metres within which a mouth lies on another river, so it is a confluence and not a mouth. */
    private const val JOIN_DISTANCE = 30.0

    /**
     * Metres of dry ground a mouth may leave before the sea.
     *
     * Not zero: the cut was made along the channel's own line, which a resample shortens by a chord. Every mouth
     * on this world measures 5 m or less.
     */
    private const val MAX_GAP = 25.0
    private const val GAP_STEP = 5.0

    /** Directions searched, in radians from the way the river was going. */
    private val AHEAD = (-6..6).map { it * PI / 12.0 }
    private const val MAX_GAP_SEARCHED = 2_000.0

    /**
     * Metres a mouth may sit under the sea.
     *
     * Earthworks laid after hydrology - a road, a bridge abutment - can lower the ground at a mouth a little.
     * The defect this guards against is a channel running on for hundreds of metres over open water.
     */
    private const val TOLERANCE = 0.5

    /**
     * Metres of bed below sea level that still count as a river arriving at the coast.
     *
     * Not zero. The bed descends towards the ocean cell the reach drained into, so a river crossing a steep
     * shelf is genuinely some way under water by the time it reaches the shoreline - eight to nineteen metres
     * on the worst of them here. What this separates is that from the whole ocean-cell depth.
     */
    private const val NEAR_SEA_LEVEL_BED = 3.0
  }
}
