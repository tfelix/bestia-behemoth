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
  val sand: FloatArray,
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

  fun isSand(i: Int): Boolean {
    return sand[i] >= 0.5f && !isSea(i)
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
     * what stops a copse from becoming a green speck with a border round it. A clearing has to be bigger than a
     * wood to be mapped: a thin stand inside a forest is still the forest to a hiker.
     */
    private const val FOREST_SMOOTHING_METRES = 260.0
    private const val MIN_FOREST_SQUARE_METRES = 400_000.0
    private const val MIN_CLEARING_SQUARE_METRES = 800_000.0
    private const val SWAMP_SMOOTHING_METRES = 120.0
    private const val MIN_SWAMP_SQUARE_METRES = 150_000.0
    private const val SAND_SMOOTHING_METRES = 40.0
    private const val MIN_SAND_SQUARE_METRES = 30_000.0
    private const val SNOW_SMOOTHING_METRES = 40.0
    private const val MIN_SNOWFIELD_SQUARE_METRES = 40_000.0

    /** How far inland, in metres of height, a land cover reaches full strength from the shoreline. */
    private const val SHORE_RAMP_METRES = 2.0

    /**
     * Caps an area field at the shoreline, so its border runs along the coast and no symbol spills into the sea.
     *
     * Averaging spreads a wood or swamp past the shore; capping by height rather than by a sea/land mask keeps the
     * border as smooth as the coastline it follows.
     */
    private fun endAtTheCoast(field: FloatArray, elevation: FloatArray, seaLevel: Double) {
      for (i in field.indices) {
        val inland = 0.5 + (elevation[i] - seaLevel) / (2 * SHORE_RAMP_METRES)
        field[i] = minOf(field[i], inland.coerceIn(0.0, 1.0).toFloat())
      }
    }

    /**
     * Caps [field] where [over] is drawn on top of it, so its border runs along that area's edge instead of
     * across it. Both are 0.5-isoline fields, so `1 - over` is below one half exactly where [over] is mapped.
     */
    private fun giveWayTo(field: FloatArray, over: FloatArray) {
      for (i in field.indices) field[i] = minOf(field[i], 1f - over[i])
    }

    fun sample(view: Viewport, scene: TrailScene): TrailFields {
      val w = view.widthPx
      val h = view.heightPx
      val elevation = FloatArray(w * h)
      val trees = FloatArray(w * h)
      val wet = FloatArray(w * h)
      val snow = FloatArray(w * h)
      val sand = FloatArray(w * h)

      for (py in 0 until h) {
        val y = view.worldY(py)
        for (px in 0 until w) {
          val x = view.worldX(px)
          val i = py * w + px
          elevation[i] = scene.elevation(x, y).toFloat()
          trees[i] = scene.treeDensity(x, y).toFloat()
          wet[i] = scene.wetness(x, y).toFloat()
          snow[i] = scene.snow(x, y).toFloat()
          sand[i] = scene.sand(x, y).toFloat()
        }
      }

      val mpp = view.metresPerPixel
      val forest = AreaField.of(trees, w, h, FOREST_SMOOTHING_METRES / mpp, MIN_FOREST_SQUARE_METRES / (mpp * mpp), MIN_CLEARING_SQUARE_METRES / (mpp * mpp))
      val swamp = AreaField.of(wet, w, h, SWAMP_SMOOTHING_METRES / mpp, MIN_SWAMP_SQUARE_METRES / (mpp * mpp), MIN_SWAMP_SQUARE_METRES / (mpp * mpp))
      endAtTheCoast(forest, elevation, scene.seaLevel)
      endAtTheCoast(swamp, elevation, scene.seaLevel)
      val sandArea = AreaField.of(sand, w, h, SAND_SMOOTHING_METRES / mpp, MIN_SAND_SQUARE_METRES / (mpp * mpp), MIN_SAND_SQUARE_METRES / (mpp * mpp))
      endAtTheCoast(sandArea, elevation, scene.seaLevel)
      val snowfield = AreaField.of(snow, w, h, SNOW_SMOOTHING_METRES / mpp, MIN_SNOWFIELD_SQUARE_METRES / (mpp * mpp), MIN_SNOWFIELD_SQUARE_METRES / (mpp * mpp))

      // The ground draws snow over swamp over forest; the forest border has to stop where they start.
      giveWayTo(forest, swamp)
      giveWayTo(forest, snowfield)

      return TrailFields(
        view = view,
        elevation = elevation,
        forest = forest,
        swamp = swamp,
        snow = snowfield,
        sand = sandArea,
        seaLevel = scene.seaLevel
      )
    }
  }
}
