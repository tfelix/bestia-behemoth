package net.bestia.zone.cartography.render

import net.bestia.worldgen.render.Colors
import net.bestia.worldgen.render.Viewport
import net.bestia.zone.cartography.render.trail.Isolines
import java.awt.BasicStroke
import java.awt.Graphics2D
import java.awt.geom.Path2D
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.roundToInt

/**
 * Contour lines for the town plan, where the atlas's mountain symbols would stand a peak on every meadow.
 *
 * The interval shrinks with the zoom, so a slope shows about as many lines at 1 m per pixel as the hiking map
 * shows at 20. Traced from the base height before any feature is stamped: building pads and street beds would
 * put a little terrace around every house.
 */
object PlanContours {

  fun draw(g: Graphics2D, view: Viewport, inputs: TileInputs, terrain: TerrainRaster) {
    val interval = intervalFor(view.metresPerPixel)
    val grid = Grid.sample(view, inputs, terrain)
    if (grid.highest < inputs.seaLevel + interval) return

    val firstStep = ceil(maxOf(grid.lowest, inputs.seaLevel + 1.0) / interval).toInt()
    val lastStep = floor(grid.highest / interval).toInt()

    for (step in firstStep..lastStep) {
      val isIndex = step % INDEX_EVERY == 0
      val minSpacing = if (isIndex) MIN_INDEX_SPACING_PIXELS else MIN_MINOR_SPACING_PIXELS
      g.stroke = BasicStroke(if (isIndex) INDEX_WIDTH else MINOR_WIDTH, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND)
      g.color = WaterInk.rgba(INK, if (isIndex) INDEX_ALPHA else MINOR_ALPHA)

      for (line in Isolines.trace(grid.values, grid.width, grid.height, step * interval)) {
        g.draw(grid.path(line, interval, minSpacing))
      }
    }
  }

  /** Metres between lines: a round number about [PIXELS_PER_INTERVAL] pixels of map. */
  private fun intervalFor(metresPerPixel: Double): Double {
    val wanted = metresPerPixel * PIXELS_PER_INTERVAL
    return INTERVALS.firstOrNull { it >= wanted } ?: INTERVALS.last()
  }

  /**
   * Heights on the tile's own pixel centres plus a [HALO], so a line that leaves the tile is traced the same way
   * on both sides of the seam.
   */
  private class Grid(
    val view: Viewport,
    val width: Int,
    val height: Int,
    val values: FloatArray,
    /** Where the map draws water, which is decided on the ground the chunks build and not on [values]. */
    val sea: BooleanArray
  ) {

    val lowest: Double = values.minOrNull()?.toDouble() ?: 0.0
    val highest: Double = values.maxOrNull()?.toDouble() ?: 0.0

    /** The line in screen pixels, with the runs too steep for their own spacing left out. */
    fun path(line: Isolines.Line, interval: Double, minSpacing: Double): Path2D.Double {
      val path = Path2D.Double()
      var drawing = false
      for (k in 0 until line.size) {
        val spacing = interval / slopeAt(line.xs[k], line.ys[k]).coerceAtLeast(1e-6)
        val x = line.xs[k] - HALO
        val y = line.ys[k] - HALO
        if (spacing < minSpacing || isSea(line.xs[k], line.ys[k])) {
          drawing = false
        } else if (drawing) {
          path.lineTo(x, y)
        } else {
          path.moveTo(x, y)
          drawing = true
        }
      }
      if (line.closed && drawing && line.size > 0) path.lineTo(line.xs[0] - HALO, line.ys[0] - HALO)
      return path
    }

    /**
     * [values] is the base height, before the features the water is decided on, so a line traced just above sea
     * level on one can lie offshore on the other. The water wins: no contour runs through it.
     */
    private fun isSea(gx: Double, gy: Double): Boolean {
      val i = gx.roundToInt().coerceIn(0, width - 1)
      val j = gy.roundToInt().coerceIn(0, height - 1)
      return sea[j * width + i]
    }

    /** Metres of height per pixel at a grid position. */
    private fun slopeAt(gx: Double, gy: Double): Double {
      val i = gx.toInt().coerceIn(1, width - 2)
      val j = gy.toInt().coerceIn(1, height - 2)
      val dx = (values[j * width + i + 1] - values[j * width + i - 1]) / 2.0
      val dy = (values[(j + 1) * width + i] - values[(j - 1) * width + i]) / 2.0
      return hypot(dx, dy)
    }

    companion object {

      fun sample(view: Viewport, inputs: TileInputs, terrain: TerrainRaster): Grid {
        val width = view.widthPx + 2 * HALO
        val height = view.heightPx + 2 * HALO
        val values = FloatArray(width * height)
        val sea = BooleanArray(width * height)
        for (gy in 0 until height) {
          for (gx in 0 until width) {
            // [HALO] is inside the raster's own halo, so every grid point has a pixel there.
            val pixel = terrain.index(gx - HALO, gy - HALO)
            val base = terrain.base[pixel].takeUnless { it.isNaN() }
              ?: inputs.baseHeight.heightAt(view.worldX(gx - HALO), view.worldY(gy - HALO))
            values[gy * width + gx] = base.toFloat()
            // The water the map draws.
            sea[gy * width + gx] = terrain.shore[pixel] > 0.0
          }
        }
        return Grid(view, width, height, values, sea)
      }
    }
  }

  /** Every fifth line is heavier, as on the hiking map, so a slope can be counted. */
  private const val INDEX_EVERY = 5

  private val INTERVALS = listOf(2.0, 5.0, 10.0, 20.0, 50.0)
  private const val PIXELS_PER_INTERVAL = 2.5

  private const val HALO = 2

  private const val MIN_MINOR_SPACING_PIXELS = 2.4
  private const val MIN_INDEX_SPACING_PIXELS = 1.1
  private const val MINOR_WIDTH = 0.6f
  private const val INDEX_WIDTH = 1.1f
  private const val MINOR_ALPHA = 0.45
  private const val INDEX_ALPHA = 0.7

  private val INK = Colors.rgb(150, 104, 62)
}
