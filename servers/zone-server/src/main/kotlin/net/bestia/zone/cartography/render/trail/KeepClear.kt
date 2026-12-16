package net.bestia.zone.cartography.render.trail

import net.bestia.worldgen.render.Viewport
import java.awt.BasicStroke
import java.awt.Color
import java.awt.Graphics2D
import java.awt.geom.Ellipse2D
import java.awt.image.BufferedImage

/**
 * Where a mark must not stand: a tree on a road, a house in a river, a contour height across a trail.
 *
 * A symbol half under a line reads as a smudge on the line, so marks are placed around the lines rather than
 * drawn under them.
 */
internal class KeepClear private constructor(
  private val ways: BufferedImage,
  private val water: BufferedImage,
  private val symbols: BufferedImage,
) {

  /** Free for an area symbol: no way, water, settlement or point of interest near. */
  fun isClear(sx: Double, sy: Double): Boolean {
    return !isSet(ways, sx, sy) && !isSet(water, sx, sy) && !isSet(symbols, sx, sy)
  }

  fun isNearWay(sx: Double, sy: Double): Boolean {
    return isSet(ways, sx, sy)
  }

  fun isOnWater(sx: Double, sy: Double): Boolean {
    return isSet(water, sx, sy)
  }

  private fun isSet(mask: BufferedImage, sx: Double, sy: Double): Boolean {
    val x = sx.toInt()
    val y = sy.toInt()
    if (x < 0 || y < 0 || x >= mask.width || y >= mask.height) return true
    return mask.raster.getSample(x, y, 0) != 0
  }

  companion object {

    private const val WAY_MARGIN_PIXELS = 7f
    private const val WATER_MARGIN_PIXELS = 1.5f
    private const val RIVER_SYMBOL_MARGIN_PIXELS = 6f
    private const val POI_CLEAR_PIXELS = 12.0

    fun of(view: Viewport, scene: TrailScene): KeepClear {
      val ways = paint(view) { g ->
        g.stroke = BasicStroke(WAY_MARGIN_PIXELS * 2, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND)
        for (way in scene.ways) g.draw(Screen.path(view, way.points))
      }

      val water = paint(view) { g ->
        for (river in scene.rivers) {
          val widest = (maxOf(river.widthMetres(0.0), river.widthMetres(1.0)) / view.metresPerPixel).toFloat()
          g.stroke = BasicStroke(widest + WATER_MARGIN_PIXELS * 2, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND)
          g.draw(Screen.path(view, river.course))
        }
        for (lake in scene.lakes) {
          val outline = Screen.path(view, lake.outline, closed = true)
          g.fill(outline)
          g.stroke = BasicStroke(WATER_MARGIN_PIXELS * 2)
          g.draw(outline)
        }
      }

      val symbols = paint(view) { g ->
        g.stroke = BasicStroke(RIVER_SYMBOL_MARGIN_PIXELS * 2, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND)
        for (river in scene.rivers) g.draw(Screen.path(view, river.course))

        for (settlement in scene.settlements) {
          val r = settlement.radiusMetres / view.metresPerPixel
          val cx = view.screenX(settlement.center.x)
          val cy = view.screenY(settlement.center.y)
          g.fill(Ellipse2D.Double(cx - r, cy - r, 2 * r, 2 * r))
        }

        for (poi in scene.pois) {
          val cx = view.screenX(poi.at.x)
          val cy = view.screenY(poi.at.y)
          g.fill(Ellipse2D.Double(cx - POI_CLEAR_PIXELS, cy - POI_CLEAR_PIXELS, 2 * POI_CLEAR_PIXELS, 2 * POI_CLEAR_PIXELS))
        }
      }

      return KeepClear(ways, water, symbols)
    }

    private fun paint(view: Viewport, draw: (Graphics2D) -> Unit): BufferedImage {
      val mask = BufferedImage(view.widthPx, view.heightPx, BufferedImage.TYPE_BYTE_GRAY)
      val g = mask.createGraphics()
      try {
        g.color = Color.WHITE
        draw(g)
      } finally {
        g.dispose()
      }
      return mask
    }
  }
}
