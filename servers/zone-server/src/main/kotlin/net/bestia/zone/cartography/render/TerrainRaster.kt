package net.bestia.zone.cartography.render

import net.bestia.worldgen.bio.Biome
import net.bestia.worldgen.core.FloatLayer
import net.bestia.worldgen.render.Viewport
import net.bestia.worldgen.vector.Aabb
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min

/**
 * The world sampled once onto a pixel grid, for every pass to read instead of re-sampling.
 *
 * Three passes want the ground height (relief, coastline, land tone) and all three want to
 * know whether a pixel is under water. Sampling per pass would mean three evaluations per pixel
 * and, worse, four chances for them to disagree about where the shore is.
 *
 * ### The halo
 *
 * The grid is [HALO] pixels larger than the viewport on every side, and the width is set by the widest thing
 * that reads a neighbour rather than by the commonest. Contours want two pixels;
 * [Coastline] runs a distance transform and rules lines out to [Coastline.REACH_PIXELS], so it wants that
 * many. A pixel whose true distance to the shore is within reach has its nearest shore pixel within reach as
 * well, so a halo of that width makes the transform exact for every distance the drawing can use - and a
 * narrower one would quietly overestimate distances near a tile edge, which is a ring of missing offset lines
 * around every tile.
 *
 * ### Where the shoreline comes from
 *
 * From the same two numbers the chunk tier fills water with: the ground a chunk builds, and the water surface
 * over it. Anything else draws a coast the player does not find. It used to be the bicubic kilometre elevation
 * against sea level, and the chunks lift that *plus* `WorldHeightField`'s detail and every height feature: on a
 * coastal shelf rising a metre per hundred, a couple of metres of detail is two or three hundred metres of
 * shoreline, so the map put sea on meadows and meadows on the sea. A raster lake was not drawn at all.
 *
 * Not from the biome raster either. `Biome.OCEAN` is a per-kilometre-cell classification, so a contour traced
 * along it is a staircase with a 1 km tread - two pixels at world zoom and sixty at 16 m per pixel. The
 * shore here is the zero crossing of [shore], so it resolves at whatever zoom asks.
 *
 * The biome raster is still what colours the land, but as a *bilinear blend of its neighbours' tones*
 * rather than a nearest lookup, read where [CoverWarp] says, so an ecotone reads as a wandering gradient instead of
 * a cell wall. Water cells are
 * dropped from that blend and the weights renormalised - otherwise every coastal pixel is a quarter sea
 * colour and the whole coast goes muddy, which is the one thing the crisp [shore] contour exists to avoid.
 */
class TerrainRaster internal constructor(
  val width: Int,
  val height: Int,

  /** The base heightfield, before any feature is stamped on it, in metres. NaN outside the world. */
  val base: DoubleArray,

  /** The ground a chunk builds, in metres: [base] plus every height feature. NaN outside the world. */
  val ground: DoubleArray,

  /**
   * Depth of the water above the ground, negative on dry land, in metres.
   *
   * The water is the chunk tier's own, by [MapWater]: the sea, a lake the priority-flood found or a pond,
   * whichever stands highest. A pixel is wet exactly where a column there fills. Rivers are left to
   * [WaterInk], which strokes each at its own width: most channels are a few metres across, so sampled here
   * at pixel centres they would come out as a dotted line at every zoom but the closest.
   *
   * [Coastline] seeds its distance transform on this field's sign changes.
   */
  val shore: DoubleArray,

  /** Biome tint per pixel, already blended and already washed with ice. Left at zero in the halo. */
  val landTone: IntArray
) {

  fun index(x: Int, y: Int): Int = (y + HALO) * width + (x + HALO)

  companion object {

    /** Sized by [Coastline.REACH_PIXELS], the widest neighbourhood any pass reads. */
    val HALO = ceil(Coastline.REACH_PIXELS).toInt() + 1

    /**
     * [shore] outside the world, where there is no ground to measure against.
     *
     * Unambiguously dry rather than zero: zero is the value the coastline tracer looks for, so a no-data
     * pixel at exactly zero would draw a shore along the edge of the world.
     */
    private const val NO_DATA_SHORE = -1.0

    /**
     * Pixels on a side of the square the features are gathered for at once.
     *
     * A feature evaluator walks every feature it was given for every pixel, so one for the whole tile would walk
     * a town's hundreds of buildings over the open sea beside it. At the closest zoom a block is a chunk, which is
     * also what the chunk tier gathers for.
     */
    private const val BLOCK_PIXELS = 32

    fun sample(view: Viewport, inputs: TileInputs, palette: AtlasPalette): TerrainRaster {
      val w = view.widthPx + 2 * HALO
      val h = view.heightPx + 2 * HALO
      val n = w * h

      val base = DoubleArray(n)
      val ground = DoubleArray(n)
      val shore = DoubleArray(n)
      val landTone = IntArray(n)

      val elevation = inputs.elevation
      val warp = CoverWarpField(inputs.seed, view.bounds.expanded(view.metresPerPixel), view.metresPerPixel)
      val cover = DoubleArray(2)

      for (blockY in 0 until h step BLOCK_PIXELS) {
        val endY = min(blockY + BLOCK_PIXELS, h)
        for (blockX in 0 until w step BLOCK_PIXELS) {
          val endX = min(blockX + BLOCK_PIXELS, w)
          val water = MapWater(inputs, blockBounds(view, blockX - HALO, blockY - HALO, endX - 1 - HALO, endY - 1 - HALO))

          for (py in blockY until endY) {
            val worldY = view.worldY(py - HALO)
            for (px in blockX until endX) {
              val worldX = view.worldX(px - HALO)
              val i = py * w + px

              if (inRange(elevation, worldX, worldY)) {
                base[i] = inputs.baseHeight.heightAt(worldX, worldY)
                val g = water.groundAt(worldX, worldY, base[i])
                ground[i] = g
                shore[i] = water.levelAt(worldX, worldY) - g
              } else {
                base[i] = Double.NaN
                ground[i] = Double.NaN
                shore[i] = NO_DATA_SHORE
              }

              if (px - HALO !in 0 until view.widthPx || py - HALO !in 0 until view.heightPx) continue

              warp.at(worldX, worldY, cover)
              landTone[i] = palette.landTone(
                blendedBiomeTone(inputs, palette, cover[0], cover[1])
                  // The bent lookup can end among water cells, which have no land tone, where the point itself does not.
                  ?: blendedBiomeTone(inputs, palette, worldX, worldY)
                  ?: palette.biomeTone(Biome.GRASSLAND),
                sampleOrZero(inputs.canopyCover, cover[0], cover[1]),
                sampleOrZero(inputs.iceThickness, cover[0], cover[1])
              )
            }
          }
        }
      }

      return TerrainRaster(w, h, base, ground, shore, landTone)
    }

    /** World bounds of the pixel centres from ([x0], [y0]) to ([x1], [y1]), and half a pixel round them. */
    private fun blockBounds(view: Viewport, x0: Int, y0: Int, x1: Int, y1: Int): Aabb {
      val margin = view.metresPerPixel
      return Aabb(
        min(view.worldX(x0), view.worldX(x1)) - margin,
        min(view.worldY(y0), view.worldY(y1)) - margin,
        max(view.worldX(x0), view.worldX(x1)) + margin,
        max(view.worldY(y0), view.worldY(y1)) + margin
      )
    }

    /**
     * Bilinear blend of the four surrounding cells' land tones, water cells excluded.
     *
     * Interpolating the *colour* is legitimate where interpolating the ordinal is not: the result is a
     * tone between two land covers, which is what an ecotone looks like, rather than an ordinal that
     * denotes a third biome nobody classified. Null where all four cells are water.
     */
    private fun blendedBiomeTone(
      inputs: TileInputs,
      palette: AtlasPalette,
      worldX: Double,
      worldY: Double
    ): Int? {
      val layer = inputs.biome
      val metresPerCell = layer.region.resolution.metresPerCell

      // Cell centres sit at (i + 0.5) cells, so shift by half before flooring to find the lower-left of
      // the four cells whose centres bracket this point.
      val fx = worldX / metresPerCell - 0.5
      val fy = worldY / metresPerCell - 0.5
      val x0 = floor(fx).toInt()
      val y0 = floor(fy).toInt()
      val tx = fx - x0
      val ty = fy - y0

      var r = 0.0
      var g = 0.0
      var b = 0.0
      var total = 0.0

      for (dy in 0..1) {
        for (dx in 0..1) {
          val x = x0 + dx
          val y = y0 + dy
          if (!layer.region.contains(x, y)) continue

          val cover = Biome.entries.getOrNull(layer[x, y]) ?: continue
          if (cover == Biome.OCEAN || cover == Biome.LAKE) continue

          val weight = (if (dx == 0) 1.0 - tx else tx) * (if (dy == 0) 1.0 - ty else ty)
          if (weight <= 0.0) continue

          val tone = palette.biomeTone(cover)
          r += weight * ((tone ushr 16) and 0xFF)
          g += weight * ((tone ushr 8) and 0xFF)
          b += weight * (tone and 0xFF)
          total += weight
        }
      }

      if (total <= 0.0) return null

      val inv = 1.0 / total
      return (((r * inv).toInt() and 0xFF) shl 16) or
          (((g * inv).toInt() and 0xFF) shl 8) or
          ((b * inv).toInt() and 0xFF)
    }

    private fun sampleOrZero(layer: FloatLayer, worldX: Double, worldY: Double): Double {
      if (!inRange(layer, worldX, worldY)) return 0.0
      val value = layer.sampleBilinear(worldX, worldY)
      return if (value.isNaN()) 0.0 else value
    }

    private fun inRange(layer: FloatLayer, worldX: Double, worldY: Double): Boolean {
      val metresPerCell = layer.region.resolution.metresPerCell
      return layer.region.contains(
        floor(worldX / metresPerCell).toInt(),
        floor(worldY / metresPerCell).toInt()
      )
    }
  }
}
