package net.bestia.zone.cartography.render.trail

import net.bestia.worldgen.core.GenRng
import net.bestia.worldgen.render.Viewport
import net.bestia.zone.cartography.render.trail.TrailScene.PoiKind
import net.bestia.zone.cartography.render.trail.TrailScene.SettlementKind
import net.bestia.zone.cartography.render.trail.TrailScene.WayKind
import java.awt.BasicStroke
import java.awt.Font
import java.awt.Graphics2D
import java.awt.geom.AffineTransform
import java.awt.geom.Arc2D
import java.awt.geom.Ellipse2D
import java.awt.geom.Line2D
import java.awt.geom.Path2D
import java.awt.geom.Rectangle2D
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Settlements, points of interest and every name on the map.
 *
 * At this scale a house is half a pixel, so houses are drawn generalised: small blocks lined up along the
 * streets and roads, thinning out from the centre. That is how a hiking map shows a village - a cluster
 * whose shape follows its roads - without pretending to show its real buildings.
 */
internal object PlaceMarks {

  private const val HOUSE_PITCH_PIXELS = 3.8
  private const val HOUSE_SETBACK_PIXELS = 3.6
  private const val CITY_HOUSE_CHANCE = 0.95
  private const val NAME_INSIDE_PIXELS = 45.0
  private const val NAME_GAP_PIXELS = 4.0
  private const val MIN_HOUSE_LENGTH_PIXELS = 2.6
  private const val YARD_METRES = 60.0
  private const val MIN_YARD_PIXELS = 3.5
  private const val MIN_HOUSE_WIDTH_PIXELS = 2.0
  private const val VILLAGE_HOUSE_CHANCE = 0.8
  private const val SYMBOL_PIXELS = 7.0

  private val sans = Font(Font.SANS_SERIF, Font.PLAIN, 1)
  private val cityFont = sans.deriveFont(Font.BOLD, 17f)
  private val villageFont = sans.deriveFont(Font.BOLD, 12.5f)
  private val poiFont = sans.deriveFont(10.5f)
  private val heightFont = sans.deriveFont(9f)
  private val waterFont = Font(Font.SERIF, Font.ITALIC, 1).deriveFont(12f)

  /** The built-up tint, drawn under the water so a river is seen running through its town. */
  fun drawBuiltUp(g: Graphics2D, view: Viewport, scene: TrailScene) {
    g.color = TrailPalette.builtUp
    val houses = scene.houses
    if (houses == null) {
      for (settlement in scene.settlements) g.fill(builtUpArea(view, settlement))
      return
    }

    // Real houses give the town its real outline: a yard around each house, merged where yards touch.
    val yard = (YARD_METRES / view.metresPerPixel).coerceAtLeast(MIN_YARD_PIXELS)
    for (house in houses) {
      val x = view.screenX(house.center.x)
      val y = view.screenY(house.center.y)
      g.fill(Ellipse2D.Double(x - yard, y - yard, yard * 2, yard * 2))
    }
  }

  fun drawHouses(g: Graphics2D, view: Viewport, scene: TrailScene, fields: TrailFields, keepClear: KeepClear) {
    g.color = TrailPalette.building
    val houses = scene.houses
    if (houses == null) {
      for (settlement in scene.settlements) houses(g, view, scene, fields, keepClear, settlement)
    } else {
      for (house in houses) house(g, view, house)
    }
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

  private fun builtUpArea(view: Viewport, settlement: TrailScene.Settlement): Path2D.Double {
    val cx = view.screenX(settlement.center.x)
    val cy = view.screenY(settlement.center.y)
    val r = settlement.radiusMetres / view.metresPerPixel * 0.8
    val seed = settlement.name.hashCode().toLong()
    val path = Path2D.Double()
    val steps = 48
    for (k in 0..steps) {
      val t = k * 2 * PI / steps
      val wobble = 1.0 + 0.12 * sin(3 * t + seed % 7) + 0.08 * sin(5 * t + seed % 11)
      val x = cx + cos(t) * r * wobble
      val y = cy + sin(t) * r * wobble
      if (k == 0) path.moveTo(x, y) else path.lineTo(x, y)
    }
    path.closePath()
    return path
  }

  /** Blocks on both sides of every road inside the settlement, more likely the nearer the centre. */
  private fun houses(g: Graphics2D, view: Viewport, scene: TrailScene, fields: TrailFields, keepClear: KeepClear, settlement: TrailScene.Settlement) {
    val cx = view.screenX(settlement.center.x)
    val cy = view.screenY(settlement.center.y)
    val r = settlement.radiusMetres / view.metresPerPixel
    val chance = if (settlement.kind == SettlementKind.CITY) CITY_HOUSE_CHANCE else VILLAGE_HOUSE_CHANCE

    for (way in scene.ways.filter { it.kind != WayKind.TRAIL }) {
      val setback = HOUSE_SETBACK_PIXELS + if (way.kind == WayKind.MAJOR_ROAD) 1.2 else 0.0
      walk(view, way, HOUSE_PITCH_PIXELS) { x, y, angle ->
        val fromCentre = hypot(x - cx, y - cy) / r
        if (fromCentre >= 1.0) return@walk

        for (side in intArrayOf(-1, 1)) {
          val hx = x + sin(angle) * setback * side
          val hy = y - cos(angle) * setback * side
          val hash = GenRng.mix64((hx * 7.0).roundToInt().toLong() * 0x1F1F1F1FL + (hy * 7.0).roundToInt())
          val draw = ((hash and 0xFFFF).toDouble() / 0xFFFF)
          if (draw > chance * (1.0 - fromCentre).pow(0.6)) continue
          if (fields.isSea(fields.index(hx.roundToInt(), hy.roundToInt())) || keepClear.isOnWater(hx, hy)) continue

          val w = 2.4 + ((hash ushr 16) and 0xFF) / 255.0 * 1.4
          val h = 2.0 + ((hash ushr 24) and 0xFF) / 255.0 * 1.0
          val box = AffineTransform.getTranslateInstance(hx, hy)
          box.rotate(angle)
          g.fill(box.createTransformedShape(Rectangle2D.Double(-w / 2, -h / 2, w, h)))
        }
      }
    }
  }

  /**
   * A real house, enlarged to a block that can still be seen. At hiking map scales a house is a fraction of a
   * pixel, and the map shows that a village is there before it shows how big each house is.
   */
  private fun house(g: Graphics2D, view: Viewport, house: TrailScene.House) {
    val length = (house.lengthMetres / view.metresPerPixel).coerceAtLeast(MIN_HOUSE_LENGTH_PIXELS)
    val width = (house.widthMetres / view.metresPerPixel).coerceAtLeast(MIN_HOUSE_WIDTH_PIXELS)
    val box = AffineTransform.getTranslateInstance(view.screenX(house.center.x), view.screenY(house.center.y))
    // Screen y points down, world y up: the bearing's y flips.
    box.rotate(atan2(-house.bearing.y, house.bearing.x))
    g.fill(box.createTransformedShape(Rectangle2D.Double(-length / 2, -width / 2, length, width)))
  }

  /** Visits points every [pitch] pixels along a way, with the way's heading there. */
  private fun walk(view: Viewport, way: TrailScene.Way, pitch: Double, visit: (Double, Double, Double) -> Unit) {
    var carried = 0.0
    for (k in 0 until way.points.size - 1) {
      val ax = view.screenX(way.points[k].x)
      val ay = view.screenY(way.points[k].y)
      val bx = view.screenX(way.points[k + 1].x)
      val by = view.screenY(way.points[k + 1].y)
      val length = hypot(bx - ax, by - ay)
      if (length <= 0.0) continue
      val angle = atan2(by - ay, bx - ax)

      var t = pitch - carried
      while (t <= length) {
        visit(ax + (bx - ax) * t / length, ay + (by - ay) * t / length, angle)
        t += pitch
      }
      carried = (carried + length) % pitch
    }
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
