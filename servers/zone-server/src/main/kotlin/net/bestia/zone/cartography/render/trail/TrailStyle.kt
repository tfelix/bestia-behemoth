package net.bestia.zone.cartography.render.trail

import net.bestia.worldgen.render.Colors
import net.bestia.worldgen.render.Viewport
import java.awt.Graphics2D
import java.awt.RenderingHints
import java.awt.image.BufferedImage
import java.awt.image.DataBufferInt
import kotlin.math.sqrt

/**
 * The world as a hiking map: contour lines carry the relief, areas carry the cover, ink carries the ways.
 *
 * A spike next to `AtlasStyle`, aimed at the close zoom where a player plans a walk (about 20 m per pixel).
 * Where the atlas draws a mountain as a symbol, this draws it as what it is: contours, a hypsometric tint that
 * turns brownish grey with height, a soft hillshade, and white where snow lies.
 *
 * ```
 * 1  ground     tint, rock, forest, swamp and sand fill, snow, sea, shade per pixel
 * 2  relief     contours, the snowfield border                             vector
 * 3  cover      forest border, swamp marks, tree pictograms               vector
 * 4  built-up   the town tint, under the water so a river shows through   vector
 * 5  water      water lines, coast, lakes, rivers                          vector
 * 6  houses     blocks along the streets, kept out of the water           vector
 * 7  ways       trails, tracks, streets, roads, then bridges             vector
 * 8  marks      points of interest, every name, then contour heights      vector
 * ```
 */
class TrailStyle {

  fun render(view: Viewport, scene: TrailScene): BufferedImage {
    val fields = TrailFields.sample(view, scene)
    val image = BufferedImage(view.widthPx, view.heightPx, BufferedImage.TYPE_INT_RGB)

    ground((image.raster.dataBuffer as DataBufferInt).data, fields)

    val keepClear = KeepClear.of(view, scene)
    val labels = LabelBoard(view.widthPx, view.heightPx)
    val g = pen(image)
    try {
      val contourLabels = ReliefInk.draw(g, fields)
      CoverInk.draw(g, fields, keepClear)
      PlaceMarks.drawBuiltUp(g, view, scene)
      WaterwayInk.draw(g, view, scene, fields)
      PlaceMarks.drawHouses(g, view, scene, fields, keepClear)
      WayInk.draw(g, view, scene)
      BridgeInk.draw(g, view, scene, fields)
      PlaceMarks.drawPois(g, view, scene, labels)
      PlaceMarks.drawNames(g, view, scene, fields, labels)
      ReliefInk.drawHeights(g, contourLabels, labels, keepClear)
    } finally {
      g.dispose()
    }

    return image
  }

  private fun pen(image: BufferedImage): Graphics2D {
    val g = image.createGraphics()
    g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON)
    g.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE)
    g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON)
    g.setRenderingHint(RenderingHints.KEY_FRACTIONALMETRICS, RenderingHints.VALUE_FRACTIONALMETRICS_ON)
    return g
  }

  private fun ground(pixels: IntArray, fields: TrailFields) {
    val mpp = fields.view.metresPerPixel
    for (i in pixels.indices) {
      val elevation = fields.elevation[i].toDouble()

      if (fields.isSea(i)) {
        val depth = (fields.seaLevel - elevation) / FULL_DEPTH_TONE_METRES
        pixels[i] = Colors.mix(TrailPalette.SEA, TrailPalette.SEA_DEEP, depth)
        continue
      }

      val snowy = fields.isSnow(i)
      var colour = when {
        snowy -> TrailPalette.SNOW
        fields.isSwamp(i) -> Colors.mix(landTone(elevation, fields, i, mpp), TrailPalette.SWAMP, SWAMP_COVER)
        fields.isForest(i) -> Colors.mix(landTone(elevation, fields, i, mpp), TrailPalette.FOREST, FOREST_COVER)
        fields.isSand(i) -> Colors.mix(landTone(elevation, fields, i, mpp), TrailPalette.SAND, SAND_COVER)
        else -> landTone(elevation, fields, i, mpp)
      }

      val light = relativeLight(fields, i, mpp)
      colour = if (light < 1.0) {
        val shadow = if (snowy) TrailPalette.SNOW_SHADOW else TrailPalette.SHADOW
        Colors.mix(colour, shadow, (1.0 - light) * if (snowy) SNOW_SHADE_STRENGTH else SHADE_STRENGTH)
      } else {
        Colors.mix(colour, TrailPalette.LIGHT, (light - 1.0) * HIGHLIGHT_STRENGTH)
      }

      pixels[i] = colour
    }
  }

  /** Height tint, greyed towards bare rock where high ground is too steep to hold soil. */
  private fun landTone(elevation: Double, fields: TrailFields, i: Int, mpp: Double): Int {
    val tint = TrailPalette.tint.rgb(elevation / TrailPalette.TINT_TOP_METRES)
    val steepness = fields.gradientMetresPerPixel(i) / mpp
    val rockiness = smoothstep(ROCK_SLOPE_FROM, ROCK_SLOPE_TO, steepness) *
      smoothstep(ROCK_FROM_METRES, ROCK_FULL_METRES, elevation)
    return Colors.mix(tint, TrailPalette.ROCK, rockiness * ROCK_STRENGTH)
  }

  /**
   * Lambert light from the north-west, relative to flat ground: 1 on a plain, above on lit slopes.
   * Relative so a plain keeps exactly its tint and only slopes are shaded.
   */
  private fun relativeLight(fields: TrailFields, i: Int, mpp: Double): Double {
    val px = i % fields.width
    val py = i / fields.width
    val e = fields.elevation
    val east = (e[fields.index(px + 1, py)] - e[fields.index(px - 1, py)]) / (2.0 * mpp) * RELIEF_EXAGGERATION
    // Rows grow southward, so north is the row above.
    val north = (e[fields.index(px, py - 1)] - e[fields.index(px, py + 1)]) / (2.0 * mpp) * RELIEF_EXAGGERATION

    val length = sqrt(east * east + north * north + 1.0)
    val shade = (-east * LIGHT_X - north * LIGHT_Y + LIGHT_Z) / length
    return (shade / LIGHT_Z).coerceAtLeast(0.0)
  }

  private fun smoothstep(from: Double, to: Double, value: Double): Double {
    val t = ((value - from) / (to - from)).coerceIn(0.0, 1.0)
    return t * t * (3.0 - 2.0 * t)
  }

  private companion object {
    const val FULL_DEPTH_TONE_METRES = 120.0
    const val FOREST_COVER = 0.85
    const val SWAMP_COVER = 0.75
    const val SAND_COVER = 0.9

    const val ROCK_SLOPE_FROM = 0.55
    const val ROCK_SLOPE_TO = 1.1
    const val ROCK_FROM_METRES = 1500.0
    const val ROCK_FULL_METRES = 2200.0
    const val ROCK_STRENGTH = 0.75

    const val RELIEF_EXAGGERATION = 1.4
    const val SHADE_STRENGTH = 0.42
    const val SNOW_SHADE_STRENGTH = 0.45
    const val HIGHLIGHT_STRENGTH = 0.35

    // Unit vector towards a sun in the north-west, 45 degrees up.
    const val LIGHT_X = -0.5
    const val LIGHT_Y = 0.5
    const val LIGHT_Z = 0.7071067811865476
  }
}
