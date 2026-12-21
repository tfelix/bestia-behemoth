package net.bestia.zone.cartography.render

import net.bestia.worldgen.core.WorldConfig
import net.bestia.worldgen.pipeline.GeneratedWorld
import net.bestia.worldgen.pipeline.StandardWorld
import net.bestia.worldgen.pipeline.TestWorlds
import net.bestia.worldgen.render.Viewport
import net.bestia.worldgen.vector.AreaFeature
import net.bestia.worldgen.vector.FeatureKind
import net.bestia.worldgen.voxel.BlockType
import net.bestia.worldgen.voxel.RiverWaterSampler
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * The map draws water where the chunks put it.
 *
 * It used to draw the sea off the kilometre elevation, which the chunks lift plus metres of detail and every height
 * feature, so the coast on the map and the coast underfoot parted by hundreds of metres on a flat shore. On this
 * patch - a river mouth on the server's own world - 5.7% of a square kilometre was wet on one and dry on the other.
 *
 * Read against materialised chunks rather than against the samplers the map is built from, because the claim is
 * about the world a player walks in, and a test reading the same samplers would agree with any mistake in them.
 */
class MapWaterTest {

  @Test
  fun `the map is wet exactly where the chunks hold water`() {
    val patch = compare(TestWorlds.get(MOUTH_WORLD), MOUTH_X, MOUTH_Y) { _, _ -> false }

    assertTrue(
      patch.wet > patch.compared / 10 && patch.wet < patch.compared * 9 / 10,
      "the patch should hold both sea and land, had ${patch.wet} of ${patch.compared} wet"
    )
    assertTrue(
      patch.disagree <= patch.compared * MAX_DISAGREEMENT,
      "the map and the chunks disagree about ${patch.disagree} of ${patch.compared} columns"
    )
  }

  @Test
  fun `the map draws an oxbow the chunks fill`() {
    val generated = TestWorlds.get(OXBOW_WORLD)
    val oxbow = generated.world.features.all()
      .filter { it.kind == FeatureKind.OXBOW_LAKE }
      .filterIsInstance<AreaFeature>()
      .firstOrNull()
    assertTrue(oxbow != null, "seed 101 at 96 cells had an oxbow and now has none")

    val box = oxbow.ring.bbox
    val patch = compare(generated, Math.floor(box.centerX), Math.floor(box.centerY), oxbow::contains)

    assertTrue(
      patch.drawnInside * 2 > patch.inside,
      "the map draws ${patch.drawnInside} of the oxbow's ${patch.inside} columns as water"
    )
    assertTrue(
      patch.disagree <= patch.compared * MAX_DISAGREEMENT,
      "the map and the chunks disagree about ${patch.disagree} of ${patch.compared} columns"
    )
  }

  private class Patch(val compared: Int, val wet: Int, val disagree: Int, val inside: Int, val drawnInside: Int)

  /** Map against chunks over a [SIZE] square at one metre a pixel, counting [inside] columns apart as well. */
  private fun compare(
    generated: GeneratedWorld,
    centreX: Double,
    centreY: Double,
    inside: (Double, Double) -> Boolean
  ): Patch {
    val inputs = TileInputs.of(generated)
    val config = generated.config
    val view = Viewport(centreX, centreY, 1.0, SIZE, SIZE)
    val terrain = TerrainRaster.sample(view, inputs, AtlasPalette.VIVID)
    val rivers = RiverWaterSampler(generated.world.features.query(view.bounds), config.voxelSize)

    var compared = 0
    var wet = 0
    var disagree = 0
    var within = 0
    var drawnWithin = 0

    for (chunkY in config.chunkOf(view.minY)..config.chunkOf(view.minY + SIZE - 1)) {
      for (chunkX in config.chunkOf(view.minX)..config.chunkOf(view.minX + SIZE - 1)) {
        val surface = generated.materializer.surfaceColumns(chunkX, chunkY)

        for (ly in 0 until config.chunkSize) {
          for (lx in 0 until config.chunkSize) {
            val worldX = (chunkX * config.chunkSize + lx) + 0.5
            val worldY = (chunkY * config.chunkSize + ly) + 0.5
            val px = (worldX - view.minX).toInt()
            val py = SIZE - 1 - (worldY - view.minY).toInt()
            if (px !in 0 until SIZE || py !in 0 until SIZE) continue

            // A river is drawn as a stroke at its own width, not in the raster: see `TerrainRaster.shore`.
            if (!rivers.surfaceAt(worldX, worldY).isNaN()) continue

            val block = surface.blockAt(lx, ly)
            val real = block == BlockType.WATER.id.toInt() || block == BlockType.ICE.id.toInt()
            val drawn = terrain.shore[terrain.index(px, py)] > 0.0

            compared++
            if (real) wet++
            if (real != drawn) disagree++
            if (inside(worldX, worldY)) {
              within++
              if (drawn) drawnWithin++
            }
          }
        }
      }
    }
    return Patch(compared, wet, disagree, within, drawnWithin)
  }

  private companion object {

    val MOUTH_WORLD: WorldConfig = StandardWorld.demoConfig(seed = 11753242L).copy(widthCells = 128, heightCells = 128)

    /** A river mouth on the coast west of Silberscar March, on whole metres so pixels land on column centres. */
    const val MOUTH_X = 34_500.0
    const val MOUTH_Y = 33_200.0

    /** `WorldSizeSanityTest`'s smallest world, which has an oxbow. */
    val OXBOW_WORLD = WorldConfig(seed = 101L, widthCells = 96, heightCells = 96, chunkSize = 32, voxelSize = 1.0)

    const val SIZE = 256

    /**
     * Share of columns the two may disagree about. Not zero: a column within a hair of its waterline rounds into
     * a voxel of water or out of one, which the continuous map does not. Measured at 0.07-0.3%; the bug was 5.7%.
     */
    const val MAX_DISAGREEMENT = 0.01
  }
}
