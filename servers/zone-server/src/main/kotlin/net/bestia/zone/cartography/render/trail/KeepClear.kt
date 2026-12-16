package net.bestia.zone.cartography.render.trail

import net.bestia.worldgen.render.Viewport
import java.awt.BasicStroke
import java.awt.Color
import java.awt.geom.Ellipse2D
import java.awt.image.BufferedImage

/**
 * Where an area symbol must not stand: on a way, in water, inside a village.
 *
 * A tree pictogram half under a road reads as a smudge on the road, so symbols are placed around the lines
 * rather than drawn under them.
 */
internal class KeepClear private constructor(private val mask: BufferedImage) {

  fun isClear(sx: Double, sy: Double): Boolean {
    val x = sx.toInt()
    val y = sy.toInt()
    if (x < 0 || y < 0 || x >= mask.width || y >= mask.height) return false
    return mask.raster.getSample(x, y, 0) == 0
  }

  companion object {

    private const val WAY_MARGIN_PIXELS = 7f
    private const val RIVER_MARGIN_PIXELS = 6f
    private const val POI_CLEAR_PIXELS = 12.0

    fun of(view: Viewport, scene: TrailScene): KeepClear {
      val mask = BufferedImage(view.widthPx, view.heightPx, BufferedImage.TYPE_BYTE_GRAY)
      val g = mask.createGraphics()
      try {
        g.color = Color.WHITE
        g.stroke = BasicStroke(WAY_MARGIN_PIXELS * 2, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND)
        for (way in scene.ways) g.draw(Screen.path(view, way.points))

        g.stroke = BasicStroke(RIVER_MARGIN_PIXELS * 2, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND)
        for (river in scene.rivers) g.draw(Screen.path(view, river.course))

        for (lake in scene.lakes) {
          val outline = Screen.path(view, lake.outline, closed = true)
          g.fill(outline)
          g.draw(outline)
        }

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
      } finally {
        g.dispose()
      }

      return KeepClear(mask)
    }
  }
}
