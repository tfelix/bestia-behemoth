package net.bestia.zone.cartography.render.trail

import net.bestia.worldgen.render.Viewport
import net.bestia.zone.cartography.render.trail.TrailScene.PoiKind
import net.bestia.zone.cartography.render.trail.TrailScene.SettlementKind
import net.bestia.zone.cartography.render.trail.TrailScene.WayKind
import java.awt.BasicStroke
import java.awt.Font
import java.awt.Graphics2D
import java.awt.geom.Arc2D
import java.awt.geom.Area
import java.awt.geom.Ellipse2D
import java.awt.geom.Line2D
import java.awt.geom.Path2D
import java.awt.geom.Rectangle2D
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Settlements, points of interest and every name on the map.
 *
 * A settlement is one built-up area at this scale, the way a hiking map shows it: its streets and houses are
 * below what a pixel can carry.
 */
internal object PlaceMarks {

  private const val NAME_INSIDE_PIXELS = 45.0
  private const val NAME_GAP_PIXELS = 4.0
  private const val YARD_METRES = 60.0
  private const val MIN_YARD_PIXELS = 3.5
  private const val STREET_FRONTAGE_METRES = 130.0
  private const val BUILT_UP_EDGE_PIXELS = 0.9f

  /** A town without streets in the scene still shows a core this share of its radius. */
  private const val CORE_SHARE = 0.35
  private const val SYMBOL_PIXELS = 7.0

  private val sans = Font(Font.SANS_SERIF, Font.PLAIN, 1)
  private val cityFont = sans.deriveFont(Font.BOLD, 17f)
  private val villageFont = sans.deriveFont(Font.BOLD, 12.5f)
  private val poiFont = sans.deriveFont(10.5f)
  private val heightFont = sans.deriveFont(9f)
  private val waterFont = Font(Font.SERIF, Font.ITALIC, 1).deriveFont(12f)

  /**
   * Built-up ground as one area with a firm edge, and nothing drawn inside it.
   *
   * At this scale a street is a pixel and a house half of one, so their detail only adds noise; what a hiker
   * needs is where the town starts. The outline comes from the real houses when the world has them, otherwise
   * from the streets. It is drawn under the water so a river is seen running through its town.
   */
  fun drawBuiltUp(g: Graphics2D, view: Viewport, scene: TrailScene) {
    val area = builtUpArea(view, scene)
    g.color = TrailPalette.builtUp
    g.fill(area)
    g.color = TrailPalette.builtUpEdge
    g.stroke = BasicStroke(BUILT_UP_EDGE_PIXELS, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND)
    g.draw(area)
  }

  private fun builtUpArea(view: Viewport, scene: TrailScene): Area {
    val area = Area()
    val yard = (YARD_METRES / view.metresPerPixel).coerceAtLeast(MIN_YARD_PIXELS)
    val houses = scene.houses
    if (houses != null) {
      // A yard around each house, merged where yards touch.
      for (house in houses) area.add(Area(disc(view.screenX(house.center.x), view.screenY(house.center.y), yard)))
      return area
    }

    // Wide enough that the frontages of two streets a block apart meet, so the town is one area, not a grid.
    val frontagePixels = STREET_FRONTAGE_METRES / view.metresPerPixel
    val frontage = BasicStroke((frontagePixels * 2).toFloat(), BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND)
    for (settlement in scene.settlements) {
      val cx = view.screenX(settlement.center.x)
      val cy = view.screenY(settlement.center.y)
      val reach = settlement.radiusMetres / view.metresPerPixel
      val town = Area(disc(cx, cy, reach * CORE_SHARE))
      for (street in scene.ways.filter { it.kind == WayKind.STREET }) {
        town.add(Area(frontage.createStrokedShape(Screen.path(view, street.points))))
      }
      town.intersect(Area(disc(cx, cy, reach)))
      area.add(town)
    }
    return area
  }

  private fun disc(x: Double, y: Double, r: Double): Ellipse2D.Double {
    return Ellipse2D.Double(x - r, y - r, r * 2, r * 2)
  }

  /** Draws each point's symbol and holds its space, so names placed afterwards go round it. */
  fun drawPois(g: Graphics2D, view: Viewport, scene: TrailScene, board: LabelBoard) {
    for (poi in scene.pois) {
      val x = view.screenX(poi.at.x)
      val y = view.screenY(poi.at.y)
      symbol(g, poi.kind, x, y)
      board.reserve(Rectangle2D.Double(x - SYMBOL_PIXELS / 2, y - SYMBOL_PIXELS / 2, SYMBOL_PIXELS, SYMBOL_PIXELS))
    }
  }


  /** Towns first, then points, then water: what a reader looks for first wins a contested spot. */
  fun drawNames(g: Graphics2D, view: Viewport, scene: TrailScene, fields: TrailFields, board: LabelBoard) {
    for (settlement in scene.settlements.sortedBy { it.kind.ordinal }) {
      val x = view.screenX(settlement.center.x)
      val y = view.screenY(settlement.center.y)
      val r = settlement.radiusMetres / view.metresPerPixel
      when (settlement.kind) {
        SettlementKind.CITY -> {
          val text = settlement.name.uppercase()
          val side = r + NAME_GAP_PIXELS + g.getFontMetrics(cityFont).stringWidth(text) / 2.0
          // Written across a town only when the town is wide enough to still show around the name.
          val beside = listOf(0.0 to -r - 10, 0.0 to r + 10, side to 0.0, -side to 0.0)
          val offsets = if (r >= NAME_INSIDE_PIXELS) listOf(0.0 to 0.0) + beside else beside
          board.place(g, text, cityFont, TrailPalette.ink, x, y, offsets)
        }

        SettlementKind.VILLAGE -> {
          val side = r + NAME_GAP_PIXELS + g.getFontMetrics(villageFont).stringWidth(settlement.name) / 2.0
          board.place(
            g, settlement.name, villageFont, TrailPalette.ink, x, y,
            listOf(side to 0.0, -side to 0.0, 0.0 to -r - 9.0, 0.0 to r + 9.0)
          )
        }
      }
    }

    for (poi in scene.pois) poiName(g, view, fields, poi, board)

    for (lake in scene.lakes) {
      val name = lake.name ?: continue
      val cx = lake.outline.sumOf { it.x } / lake.outline.size
      val cy = lake.outline.sumOf { it.y } / lake.outline.size
      board.place(g, name, waterFont, TrailPalette.waterInk, view.screenX(cx), view.screenY(cy), listOf(0.0 to 0.0, 0.0 to 16.0))
    }

    for (river in scene.rivers) {
      val name = river.name ?: continue
      // Several spots along the course, so a name crowded out of one can still land on another.
      for (along in listOf(0.55, 0.35, 0.75, 0.2)) {
        if (riverName(g, view, river, name, along, board)) break
      }
    }
  }

  private fun poiName(g: Graphics2D, view: Viewport, fields: TrailFields, poi: TrailScene.Poi, board: LabelBoard) {
    val x = view.screenX(poi.at.x)
    val y = view.screenY(poi.at.y)
    val name = poi.name
    val showsHeight = poi.kind == PoiKind.PEAK || poi.kind == PoiKind.PASS || poi.kind == PoiKind.HUT

    if (poi.kind == PoiKind.PEAK || poi.kind == PoiKind.PASS) {
      // A summit's name sits above its triangle and its height below, the way every alpine map does it.
      val named = name == null || board.place(g, name, poiFont, TrailPalette.ink, x, y, listOf(0.0 to -11.0, 0.0 to 11.0))
      if (named) {
        val height = fields.sample(fields.elevation, x, y).roundToInt().toString()
        board.place(g, height, heightFont, TrailPalette.ink, x, y, listOf(0.0 to 10.0, 22.0 to 0.0, -22.0 to 0.0))
      }
      return
    }

    if (name == null) return
    val text = if (showsHeight) "$name ${fields.sample(fields.elevation, x, y).roundToInt()}" else name
    val colour = if (poi.kind == PoiKind.SPRING) TrailPalette.waterInk else TrailPalette.ink
    board.place(g, text, poiFont, colour, x, y, aroundPoint(8.0, 9.0))
  }

  private fun riverName(g: Graphics2D, view: Viewport, river: TrailScene.River, name: String, along: Double, board: LabelBoard): Boolean {
    val course = river.course
    val k = (along * (course.size - 1)).roundToInt().coerceIn(2, course.size - 3)
    val a = course[k - 2]
    val b = course[k + 2]
    val angle = atan2(view.screenY(b.y) - view.screenY(a.y), view.screenX(b.x) - view.screenX(a.x))
    // Beside the river rather than on it, on the side the normal points to.
    val offset = 9.0
    val x = view.screenX(course[k].x) + sin(angle) * offset
    val y = view.screenY(course[k].y) - cos(angle) * offset
    return board.placeRotated(g, name, waterFont, TrailPalette.waterInk, x, y, angle)
  }

  /** Candidate centres for a horizontal label: right of the point, left, above, below. */
  private fun aroundPoint(gap: Double, lift: Double): List<Pair<Double, Double>> {
    return listOf(gap * 3.5 to 0.0, -gap * 3.5 to 0.0, 0.0 to -lift - 4, 0.0 to lift + 4)
  }

  fun symbol(g: Graphics2D, kind: PoiKind, x: Double, y: Double) {
    val s = SYMBOL_PIXELS
    g.stroke = BasicStroke(1.2f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND)
    when (kind) {
      PoiKind.PEAK -> {
        g.color = TrailPalette.ink
        g.fill(triangle(x, y, s))
      }

      PoiKind.PASS -> {
        // ")(" - two banks of a saddle, opening away from the way through it.
        g.color = TrailPalette.ink
        g.draw(Arc2D.Double(x - s * 0.9, y - s / 2, s * 0.6, s, -60.0, 120.0, Arc2D.OPEN))
        g.draw(Arc2D.Double(x + s * 0.3, y - s / 2, s * 0.6, s, 120.0, 120.0, Arc2D.OPEN))
      }

      PoiKind.HUT -> {
        val house = Path2D.Double()
        house.moveTo(x - s / 2, y + s / 2)
        house.lineTo(x - s / 2, y - s * 0.05)
        house.lineTo(x, y - s * 0.55)
        house.lineTo(x + s / 2, y - s * 0.05)
        house.lineTo(x + s / 2, y + s / 2)
        house.closePath()
        g.color = TrailPalette.hut
        g.fill(house)
        g.color = TrailPalette.ink
        g.stroke = BasicStroke(0.9f)
        g.draw(house)
      }

      PoiKind.VIEWPOINT -> {
        g.color = TrailPalette.ink
        g.fill(Ellipse2D.Double(x - 1.8, y - 1.8, 3.6, 3.6))
        g.stroke = BasicStroke(1.0f)
        for (k in 0 until 8) {
          val t = k * PI / 4
          g.draw(Line2D.Double(x + cos(t) * 3.0, y + sin(t) * 3.0, x + cos(t) * 5.2, y + sin(t) * 5.2))
        }
      }

      PoiKind.CHAPEL -> {
        g.color = TrailPalette.ink
        g.stroke = BasicStroke(1.6f)
        g.draw(Line2D.Double(x, y - s / 2, x, y + s / 2))
        g.draw(Line2D.Double(x - s * 0.32, y - s * 0.15, x + s * 0.32, y - s * 0.15))
      }

      PoiKind.RUIN -> {
        // A broken tower: a square with a gap in its top.
        g.color = TrailPalette.ink
        g.stroke = BasicStroke(1.2f)
        val half = s * 0.4
        g.draw(Line2D.Double(x - half, y - half, x - half, y + half))
        g.draw(Line2D.Double(x - half, y + half, x + half, y + half))
        g.draw(Line2D.Double(x + half, y + half, x + half, y - half * 0.2))
        g.draw(Line2D.Double(x - half, y - half, x - half * 0.1, y - half))
      }

      PoiKind.SPRING -> {
        g.color = TrailPalette.waterInk
        g.stroke = BasicStroke(1.1f)
        g.draw(Ellipse2D.Double(x - 3.0, y - 3.0, 6.0, 6.0))
        g.fill(Ellipse2D.Double(x - 1.1, y - 1.1, 2.2, 2.2))
      }
    }
  }

  private fun triangle(x: Double, y: Double, s: Double): Path2D.Double {
    val path = Path2D.Double()
    path.moveTo(x, y - s * 0.5)
    path.lineTo(x + s * 0.5, y + s * 0.38)
    path.lineTo(x - s * 0.5, y + s * 0.38)
    path.closePath()
    return path
  }
}
