package net.bestia.zone.cartography.render.trail

import net.bestia.zone.cartography.render.trail.TrailScene.PoiKind
import net.bestia.zone.cartography.render.trail.TrailScene.WayKind
import java.awt.BasicStroke
import java.awt.Color
import java.awt.Font
import java.awt.Graphics2D
import java.awt.RenderingHints
import java.awt.geom.Line2D
import java.awt.geom.Rectangle2D
import java.awt.geom.RoundRectangle2D

/**
 * A key to the trail map's signs, drawn with the same ink calls as the map so the two cannot drift apart.
 *
 * Not part of [TrailStyle]: a tile has no room for a legend. The sample render and the client draw it once,
 * beside the map.
 */
object TrailLegend {

  private const val ROW_PIXELS = 17.0
  private const val SWATCH_WIDTH = 30.0
  private const val PADDING = 10.0
  private const val WIDTH = 200.0

  private val title = Font(Font.SANS_SERIF, Font.BOLD, 1).deriveFont(11.5f)
  private val text = Font(Font.SANS_SERIF, Font.PLAIN, 1).deriveFont(10.5f)

  private class Row(val label: String, val swatch: (Graphics2D, Rectangle2D) -> Unit)

  private val rows = listOf(
    Row("Main road") { g, r -> WayInk.sample(g, WayKind.MAJOR_ROAD, midline(r)) },
    Row("Street") { g, r -> WayInk.sample(g, WayKind.STREET, midline(r)) },
    Row("Track") { g, r -> WayInk.sample(g, WayKind.MINOR_ROAD, midline(r)) },
    Row("Trail, marked footpath") { g, r -> WayInk.sample(g, WayKind.TRAIL, midline(r)) },
    Row("River, lake") { g, r -> line(g, midline(r), TrailPalette.waterInk, 2f) },
    Row("Forest") { g, r ->
      area(g, r, TrailPalette.FOREST, TrailPalette.forestEdge)
      g.color = TrailPalette.treeInk
      g.stroke = BasicStroke(0.9f)
      CoverInk.conifer(g, r.centerX - 6, r.centerY + 1)
      CoverInk.broadleaf(g, r.centerX + 6, r.centerY + 1)
    },
    Row("Swamp") { g, r ->
      area(g, r, TrailPalette.SWAMP, null)
      CoverInk.swampMark(g, r.centerX, r.centerY + 2)
    },
    Row("Sand, beach") { g, r -> area(g, r, TrailPalette.SAND, null) },
    Row("Snow, glacier") { g, r -> area(g, r, TrailPalette.SNOW, TrailPalette.contourOnSnow) },
    Row("Contours ${ReliefInk.INTERVAL_METRES.toInt()} m") { g, r ->
      line(g, Line2D.Double(r.minX, r.centerY - 2, r.maxX, r.centerY - 2), TrailPalette.contour, 0.55f)
      line(g, Line2D.Double(r.minX, r.centerY + 2, r.maxX, r.centerY + 2), TrailPalette.contour, 1.0f)
    },
    Row("Water lines off a coast") { g, r ->
      area(g, r, TrailPalette.SEA, TrailPalette.waterInk)
      line(g, Line2D.Double(r.minX + 4, r.centerY + 1, r.maxX - 6, r.centerY + 1), TrailPalette.waterInk, 0.75f)
    },
    Row("Built-up area, houses") { g, r ->
      area(g, r, TrailPalette.builtUp.rgb, null)
      g.color = TrailPalette.building
      for (k in 0 until 4) g.fill(Rectangle2D.Double(r.minX + 4 + k * 6, r.centerY - 1.5, 3.4, 2.8))
    },
    poi("Peak with height", PoiKind.PEAK),
    poi("Pass", PoiKind.PASS),
    poi("Mountain hut", PoiKind.HUT),
    poi("Viewpoint", PoiKind.VIEWPOINT),
    poi("Chapel", PoiKind.CHAPEL),
    poi("Ruin", PoiKind.RUIN),
    poi("Spring", PoiKind.SPRING),
  )

  /** Draws the key with its top-right corner at ([right], [top]). */
  fun draw(g: Graphics2D, right: Double, top: Double) {
    g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON)
    g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON)

    val height = PADDING * 2 + ROW_PIXELS * (rows.size + 1)
    val left = right - WIDTH
    val box = RoundRectangle2D.Double(left, top, WIDTH, height, 8.0, 8.0)
    g.color = Color(255, 255, 255, 232)
    g.fill(box)
    g.color = TrailPalette.ink
    g.stroke = BasicStroke(0.8f)
    g.draw(box)

    g.font = title
    g.drawString("Legend", (left + PADDING).toFloat(), (top + PADDING + 11).toFloat())

    g.font = text
    rows.forEachIndexed { k, row ->
      val y = top + PADDING + ROW_PIXELS * (k + 1)
      val swatch = Rectangle2D.Double(left + PADDING, y + 3, SWATCH_WIDTH, ROW_PIXELS - 6)
      row.swatch(g, swatch)
      g.color = TrailPalette.ink
      g.font = text
      g.drawString(row.label, (swatch.maxX + 8).toFloat(), (y + ROW_PIXELS - 5).toFloat())
    }
  }

  private fun poi(label: String, kind: PoiKind): Row {
    return Row(label) { g, r -> PlaceMarks.symbol(g, kind, r.centerX, r.centerY) }
  }

  private fun midline(r: Rectangle2D): Line2D.Double {
    return Line2D.Double(r.minX, r.centerY, r.maxX, r.centerY)
  }

  private fun line(g: Graphics2D, shape: Line2D, colour: Color, width: Float) {
    g.color = colour
    g.stroke = BasicStroke(width, BasicStroke.CAP_BUTT, BasicStroke.JOIN_ROUND)
    g.draw(shape)
  }

  private fun area(g: Graphics2D, r: Rectangle2D, fill: Int, edge: Color?) {
    g.color = Color(fill)
    g.fill(r)
    if (edge != null) {
      g.color = edge
      g.stroke = BasicStroke(0.9f)
      g.draw(r)
    }
  }
}
