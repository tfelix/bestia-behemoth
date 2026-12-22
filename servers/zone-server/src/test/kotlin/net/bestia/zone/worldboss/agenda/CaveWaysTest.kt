package net.bestia.zone.worldboss.agenda

import net.bestia.worldgen.core.WorldConfig
import net.bestia.worldgen.karst.CaveChannels
import net.bestia.worldgen.pipeline.TestWorlds
import net.bestia.worldgen.vector.FeatureKind
import net.bestia.worldgen.vector.MarkerFeature
import net.bestia.worldgen.vector.PointMarker
import net.bestia.worldgen.vector.Vec2d
import net.bestia.zone.navigation.route.GroundRoute.Point
import org.junit.jupiter.api.Test
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/** From the end of every gallery, as the deep end of any of them may be a lair. */
class CaveWaysTest {

  /** Not every small world has a cave. */
  private val generated = (1L..12L).asSequence()
    .map { TestWorlds.get(WorldConfig(seed = it, widthCells = 64, heightCells = 64)) }
    .first { world -> world.world.features.all().any { it.kind == FeatureKind.CAVE_ENTRANCE } }
  private val metres = generated.config.voxelSize

  private val withEntrance = generated.world.features.all()
    .filter { it.kind == FeatureKind.CAVE_ENTRANCE }
    .filterIsInstance<PointMarker>()
    .map { it.attribute(CaveChannels.SYSTEM).toInt() }
    .toSet()
  private val waysByEnd: Map<Vec2d, List<Point>> = generated.world.features.all()
    .filter { it.kind == FeatureKind.CAVE_PASSAGE }
    .filterIsInstance<MarkerFeature>()
    .filter { systemOf(it) in withEntrance }
    .map { it.centerline.points.last() }
    .associateWith { assertNotNull(CaveWays.out(generated, it)).points }

  private fun systemOf(gallery: MarkerFeature): Int {
    val table = assertNotNull(gallery.stations)

    return table.valueAt(table.channel(CaveChannels.SYSTEM), 0).toInt()
  }

  @Test
  fun `the way begins at the lair and ends in the open`() {
    assertTrue(waysByEnd.isNotEmpty(), "the test world has no cave to walk out of")

    waysByEnd.forEach { (lair, way) ->
      val start = way.first()
      val end = way.last()
      val surface = generated.base.heightAt(end.x * metres, end.y * metres)

      assertTrue(hypot(start.x - lair.x / metres, start.y - lair.y / metres) < 2, "from $start for a lair at $lair")
      assertTrue(abs(assertNotNull(end.z) * metres - surface) < 25, "it ends at height ${end.z}, the ground is at $surface")
    }
  }

  @Test
  fun `it follows the galleries station by station`() {
    waysByEnd.values.forEach { way ->
      way.zipWithNext { from, to -> assertTrue(from.distanceTo(to) < LONGEST_STEP, "from $from to $to") }
    }
  }

  private companion object {
    /** Tiles between two stations of a gallery, with room for rounding. */
    const val LONGEST_STEP = 21.0
  }
}
