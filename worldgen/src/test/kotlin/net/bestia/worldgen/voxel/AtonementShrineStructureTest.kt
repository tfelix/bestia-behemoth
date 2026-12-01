package net.bestia.worldgen.voxel

import net.bestia.worldgen.atonement.AtonementShrineChannels
import net.bestia.worldgen.vector.FeatureId
import net.bestia.worldgen.vector.FeatureKind
import net.bestia.worldgen.vector.PointMarker
import net.bestia.worldgen.vector.StationTable
import net.bestia.worldgen.vector.Vec2d
import kotlin.math.sqrt
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class AtonementShrineStructureTest {

  private val structures = TownStructures(listOf(shrineAt(CENTRE)), seed = 1L)

  @Test
  fun `the dais in the middle stands above the platform`() {
    val dais = spansAt(CENTRE.x, CENTRE.y).ceiling()
    val platform = spansAt(CENTRE.x + RADIUS * 0.5, CENTRE.y).ceiling()

    assertTrue(platform > GROUND, "the platform stands on the ground")
    assertTrue(dais > platform, "dais $dais, platform $platform")
  }

  @Test
  fun `an obsidian pillar stands on each diagonal`() {
    val offset = RADIUS * 0.72 / sqrt(2.0)
    for ((signX, signY) in listOf(1 to 1, 1 to -1, -1 to 1, -1 to -1)) {
      val spans = spansAt(CENTRE.x + signX * offset, CENTRE.y + signY * offset)
      val blocks = (0 until spans.count).map { spans.blockOf(it) }
      assertTrue(BlockType.OBSIDIAN.id in blocks, "no pillar at ($signX, $signY)")
    }
  }

  @Test
  fun `nothing is built past the radius`() {
    assertEquals(0, spansAt(CENTRE.x + RADIUS + 1.0, CENTRE.y).count)
  }

  private fun spansAt(x: Double, y: Double): StructureSpans {
    val spans = StructureSpans()
    structures.columnAt(x, y, GROUND, spans)
    return spans
  }

  private fun shrineAt(at: Vec2d): PointMarker {
    return PointMarker(
      id = FeatureId(1L),
      kind = FeatureKind.ATONEMENT_SHRINE,
      position = at,
      attributes = StationTable.Builder(stationCount = 1)
        .channel(AtonementShrineChannels.INDEX) { 0.0 }
        .channel(AtonementShrineChannels.REMOTENESS) { 9_000.0 }
        .channel(AtonementShrineChannels.RADIUS) { RADIUS }
        .build()
    )
  }

  private companion object {
    val CENTRE = Vec2d(500.0, 500.0)
    const val RADIUS = 12.0
    const val GROUND = 40.0
  }
}
