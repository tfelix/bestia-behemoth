package net.bestia.zone.cartography.render.trail

import net.bestia.worldgen.render.Viewport
import java.awt.BasicStroke
import java.awt.Color
import java.awt.Graphics2D
import java.awt.geom.Line2D

/** The coastline, lakes and rivers, all in one blue so water reads as one system. */
internal object WaterwayInk {

  private const val COAST_WIDTH = 1.2f
  private const val LAKE_SHORE_WIDTH = 1.0f
  private const val MIN_RIVER_PIXELS = 0.9

  fun draw(g: Graphics2D, view: Viewport, scene: TrailScene, fields: TrailFields) {
    g.color = TrailPalette.waterInk
    g.stroke = BasicStroke(COAST_WIDTH, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND)
    for (line in Isolines.trace(fields.elevation, fields.width, fields.height, fields.seaLevel)) g.draw(Screen.path(line))

    for (lake in scene.lakes) {
      val shore = Screen.path(view, lake.outline, closed = true)
      g.color = Color(TrailPalette.LAKE)
      g.fill(shore)
      g.color = TrailPalette.waterInk
      g.stroke = BasicStroke(LAKE_SHORE_WIDTH, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND)
      g.draw(shore)
    }

    g.color = TrailPalette.waterInk
    for (river in scene.rivers) river(g, view, river)
  }

  /** Stroked a segment at a time, because a river widens downstream and a stroke has one width. */
  private fun river(g: Graphics2D, view: Viewport, river: TrailScene.River) {
    val course = river.course
    for (k in 0 until course.size - 1) {
      val along = k.toDouble() / (course.size - 1)
      val metres = river.sourceWidthMetres + (river.mouthWidthMetres - river.sourceWidthMetres) * along
      val pixels = (metres / view.metresPerPixel).coerceAtLeast(MIN_RIVER_PIXELS)
      g.stroke = BasicStroke(pixels.toFloat(), BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND)
      g.draw(
        Line2D.Double(
          view.screenX(course[k].x), view.screenY(course[k].y),
          view.screenX(course[k + 1].x), view.screenY(course[k + 1].y)
        )
      )
    }
  }
}
