package net.bestia.zone.cartography.render.trail

import net.bestia.worldgen.render.Viewport
import kotlin.math.roundToInt

/**
 * The scene sampled once per pixel, with forest, swamp and snow turned from densities into areas.
 *
 * Every area field is a float grid whose 0.5 isoline is the area's border. The fill reads the same field
 * per pixel that the border is traced from, so a filled forest and its drawn edge can never disagree.
 */
internal class TrailFields(
  val view: Viewport,
  val elevation: FloatArray,
  val forest: FloatArray,
  val swamp: FloatArray,
  val snow: FloatArray,
  val seaLevel: Double,
) {

  val width: Int get() = view.widthPx
  val height: Int get() = view.heightPx

  fun index(px: Int, py: Int): Int {
    return py.coerceIn(0, height - 1) * width + px.coerceIn(0, width - 1)
  }

  fun isSea(i: Int): Boolean {
    return elevation[i] < seaLevel
  }

  fun isForest(i: Int): Boolean {
    return forest[i] >= 0.5f && !isSea(i)
  }

  fun isSwamp(i: Int): Boolean {
    return swamp[i] >= 0.5f && !isSea(i)
  }

  fun isSnow(i: Int): Boolean {
    return snow[i] >= 0.5f
  }

  /** Field value at a fractional pixel position, for symbols placed in world space. */
  fun sample(field: FloatArray, sx: Double, sy: Double): Float {
    return field[index(sx.roundToInt(), sy.roundToInt())]
  }

  /** Rise per pixel, steepest direction. Drives contour thinning and the rock tint. */
  fun gradientMetresPerPixel(i: Int): Double {
    val px = i % width
    val py = i / width
    val dx = (elevation[index(px + 1, py)] - elevation[index(px - 1, py)]) / 2.0
    val dy = (elevation[index(px, py + 1)] - elevation[index(px, py - 1)]) / 2.0
    return Math.hypot(dx, dy)
  }

  companion object {

    /**
     * How far tree density is averaged before it is called a forest, and the smallest wood worth a border.
     *
     * The averaging is what turns scattered trees into either a wood or open ground; the minimum area is
     * what stops a copse from becoming a green speck with a border round it.
     */
    private const val FOREST_SMOOTHING_METRES = 140.0
    private const val MIN_FOREST_SQUARE_METRES = 250_000.0
    private const val MIN_CLEARING_SQUARE_METRES = 120_000.0
    private const val SWAMP_SMOOTHING_METRES = 120.0
    private const val MIN_SWAMP_SQUARE_METRES = 150_000.0
    private const val SNOW_SMOOTHING_METRES = 40.0
    private const val MIN_SNOWFIELD_SQUARE_METRES = 40_000.0

    fun sample(view: Viewport, scene: TrailScene): TrailFields {
      val w = view.widthPx
      val h = view.heightPx
      val elevation = FloatArray(w * h)
      val trees = FloatArray(w * h)
      val wet = FloatArray(w * h)
      val snow = FloatArray(w * h)

      for (py in 0 until h) {
        val y = view.worldY(py)
        for (px in 0 until w) {
          val x = view.worldX(px)
          val i = py * w + px
          elevation[i] = scene.elevation(x, y).toFloat()
          trees[i] = scene.treeDensity(x, y).toFloat()
          wet[i] = scene.wetness(x, y).toFloat()
          snow[i] = scene.snow(x, y).toFloat()
        }
      }

      val mpp = view.metresPerPixel
      return TrailFields(
        view = view,
        elevation = elevation,
        forest = AreaField.of(trees, w, h, FOREST_SMOOTHING_METRES / mpp, MIN_FOREST_SQUARE_METRES / (mpp * mpp), MIN_CLEARING_SQUARE_METRES / (mpp * mpp)),
        swamp = AreaField.of(wet, w, h, SWAMP_SMOOTHING_METRES / mpp, MIN_SWAMP_SQUARE_METRES / (mpp * mpp), MIN_SWAMP_SQUARE_METRES / (mpp * mpp)),
        snow = AreaField.of(snow, w, h, SNOW_SMOOTHING_METRES / mpp, MIN_SNOWFIELD_SQUARE_METRES / (mpp * mpp), MIN_SNOWFIELD_SQUARE_METRES / (mpp * mpp)),
        seaLevel = scene.seaLevel
      )
    }
  }
}
