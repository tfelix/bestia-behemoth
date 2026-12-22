package net.bestia.zone.cartography.render

import net.bestia.worldgen.vector.Aabb
import net.bestia.worldgen.vector.FeatureEvaluator
import net.bestia.worldgen.vector.PolylineFeature
import net.bestia.worldgen.vector.Vec2d
import net.bestia.worldgen.vector.VectorFeature
import net.bestia.worldgen.voxel.ColumnWater
import net.bestia.worldgen.voxel.PondWaterSampler
import net.bestia.worldgen.voxel.SurfaceSampler
import kotlin.math.floor
import kotlin.math.hypot

/**
 * The chunk tier's ground and standing water over one patch of the map, from the features that reach it.
 *
 * What the map decides water by, so that it shows the water a player finds: the ground is the base heightfield
 * with every height feature stamped on it, as `ChunkHeightSampler` builds a column, and the water is the highest
 * of the sea or a raster lake and a pond, by `ColumnWater`, the rule `ChunkMaterializer` fills with.
 * Rivers are left out, for [TerrainRaster.shore]'s reason.
 *
 * Built like a chunk's own samplers: the feature index stores each feature's bounds already grown by its reach,
 * so [bounds] alone finds everything that can touch a point inside it. Not thread-safe, like the evaluator
 * inside it.
 */
internal class MapWater(private val inputs: TileInputs, bounds: Aabb) {

  private val features = inputs.featuresIn(bounds).filter { reaches(it, bounds) }
  private val carved = FeatureEvaluator(features)
  private val ponds = PondWaterSampler(features)

  /** @param base the base height there, for a caller that has it already */
  fun groundAt(worldX: Double, worldY: Double, base: Double = inputs.baseHeight.heightAt(worldX, worldY)): Double {
    return if (carved.isEmpty) base else carved.heightAt(worldX, worldY, base)
  }

  fun levelAt(worldX: Double, worldY: Double): Double = ColumnWater.highest(
    standing = SurfaceSampler.standingWaterAt(inputs.lakeId, inputs.waterLevel, inputs.seaLevel, worldX, worldY),
    flowing = Double.NaN,
    impounded = ponds.surfaceAt(worldX, worldY)
  )

  companion object {

    /**
     * Whether [feature] can change a point inside [bounds] at all.
     *
     * The index answers by bounding box, and a river's box is most of a tile: every pixel then projected onto
     * every station of the river to learn it was a kilometre away, which was nine tenths of the time a tile took.
     * One projection from the middle of the patch settles it for the whole patch.
     */
    private fun reaches(feature: VectorFeature, bounds: Aabb): Boolean {
      if (feature !is PolylineFeature) return true

      val middle = Vec2d((bounds.minX + bounds.maxX) / 2.0, (bounds.minY + bounds.maxY) / 2.0)
      val halfDiagonal = hypot(bounds.maxX - bounds.minX, bounds.maxY - bounds.minY) / 2.0
      return feature.centerline.project(middle).distance <= halfDiagonal + feature.corridorWidthMax
    }

  }

  /**
   * Whether single points are under water, for a pass that asks about scattered points rather than a raster.
   *
   * Gathers the features for a square of [blockMetres] at a time and keeps them, because the points of such a pass
   * stand close together. Which square a point falls in never changes its answer.
   */
  class Probe(private val inputs: TileInputs, private val blockMetres: Double) {

    private val blocks = HashMap<Pair<Long, Long>, MapWater>()

    fun isWetAt(worldX: Double, worldY: Double): Boolean {
      val x = floor(worldX / blockMetres).toLong()
      val y = floor(worldY / blockMetres).toLong()
      val water = blocks.getOrPut(x to y) {
        // The far edges belong to the next block, but rounding can put a point just past them.
        val bounds = Aabb(x * blockMetres, y * blockMetres, (x + 1) * blockMetres, (y + 1) * blockMetres)
        MapWater(inputs, bounds.expanded(EDGE_METRES))
      }
      return water.levelAt(worldX, worldY) > water.groundAt(worldX, worldY)
    }

    private companion object {
      const val EDGE_METRES = 0.01
    }
  }
}
