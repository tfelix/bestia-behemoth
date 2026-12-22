package net.bestia.zone.cartography.render

import net.bestia.worldgen.civ.SettlementTier
import net.bestia.worldgen.render.Colors
import net.bestia.worldgen.vector.FeatureKind
import java.awt.BasicStroke
import java.awt.Color
import java.awt.Graphics2D
import java.awt.Shape
import java.awt.geom.AffineTransform
import java.awt.geom.Ellipse2D
import java.awt.geom.Path2D
import java.awt.geom.Rectangle2D
import kotlin.math.cos
import kotlin.math.sin

/**
 * The symbols of settlements and sites: small coloured pictures in ink outline, lit from the upper left like the
 * landscape in [Glyphs].
 *
 * Each is drawn in a frame of its own, from -1 to 1 either way with y down and its foot at [FOOT], so a symbol
 * keeps its shape at any size. Every kind has its own: a reader should tell a mine from a monument with no legend.
 */
object PlaceSymbols {

  /** Hamlet: a hut. Village: two houses. Town: houses round a church. City: walls, a gate and towers. */
  fun settlement(g: Graphics2D, x: Double, y: Double, tier: SettlementTier, radius: Double, palette: AtlasPalette) {
    val sketch = Sketch(palette, SETTLEMENT_PEN)

    when (tier) {
      SettlementTier.HAMLET -> sketch.house(-0.95, FOOT, 1.9, 1.5, STRAW)

      SettlementTier.VILLAGE -> {
        sketch.house(-0.95, 0.42, 1.15, 0.95, CLAY)
        sketch.house(-0.30, FOOT, 1.30, 1.10, CLAY)
      }

      SettlementTier.TOWN -> {
        sketch.tower(0.02, 0.45, 0.42, 0.72, 0.62, SLATE)
        sketch.house(-1.00, 0.62, 0.95, 0.82, CLAY)
        sketch.house(0.12, 0.62, 0.92, 0.78, CLAY)
        sketch.house(-0.52, FOOT + 0.06, 1.00, 0.76, CLAY)
      }

      SettlementTier.CITY -> {
        sketch.tower(0.0, 0.30, 0.46, 0.86, 0.50, SLATE)
        sketch.house(-0.72, 0.36, 0.62, 0.56, CLAY)
        sketch.house(0.16, 0.36, 0.62, 0.56, CLAY)
        sketch.battlements(-0.86, 0.86, 0.20, FOOT, 0.17, 5)
        sketch.tower(-0.84, FOOT, 0.38, 0.80, 0.40, CLAY)
        sketch.tower(0.84, FOOT, 0.38, 0.80, 0.40, CLAY)
        sketch.body(DARK, arch(0.0, FOOT, 0.36, 0.44))
      }
    }
    sketch.draw(g, x, y, radius)
  }

  /** The else arm is for a kind that [MapVisibility.of] lets onto the map before it has a symbol. */
  fun site(g: Graphics2D, x: Double, y: Double, kind: FeatureKind, radius: Double, palette: AtlasPalette) {
    val sketch = Sketch(palette, SITE_PEN)

    when (kind) {
      FeatureKind.FORT -> fort(sketch)
      FeatureKind.MONASTERY -> monastery(sketch)
      FeatureKind.LIGHTHOUSE -> lighthouse(sketch)
      FeatureKind.ROADSIDE_INN -> inn(sketch)
      FeatureKind.MINE -> mine(sketch)
      FeatureKind.MONUMENT -> monument(sketch)

      FeatureKind.RUIN -> ruin(sketch, STONE, STONE_SHADE)
      FeatureKind.ASH_RUIN -> ashRuin(sketch)
      FeatureKind.TOMB -> tomb(sketch)
      FeatureKind.BATTLEFIELD -> battlefield(sketch)

      FeatureKind.VOLCANIC_VENT -> vent(sketch)
      FeatureKind.LAVA_POOL -> lavaPool(sketch)
      FeatureKind.WOUND -> wound(sketch)

      FeatureKind.SHRINE -> shrine(sketch)
      FeatureKind.SANCTUARY -> sanctuary(sketch)
      FeatureKind.SEAL -> seal(sketch)

      else -> star(sketch)
    }
    sketch.draw(g, x, y, radius)
  }

  private fun fort(sketch: Sketch) {
    sketch.rod(DARK, 0.08, line(0.0, -0.55, 0.0, -1.25))
    sketch.body(CLAY.lit, polygon(0.02, -1.25, 0.62, -1.06, 0.02, -0.86))
    sketch.battlements(-0.72, 0.72, -0.50, FOOT, 0.30, 3)
    sketch.shade(STONE_SHADE, box(0.28, -0.42, 0.40, FOOT + 0.38))
    sketch.body(DARK, arch(0.0, FOOT, 0.44, 0.62))
  }

  private fun monastery(sketch: Sketch) {
    sketch.house(-0.55, FOOT, 1.55, 1.05, SLATE)
    sketch.tower(-0.62, FOOT, 0.50, 1.02, 0.62, SLATE)
    sketch.body(GOLD, disc(-0.62, -0.88, 0.13))
  }

  private fun lighthouse(sketch: Sketch) {
    sketch.shade(GOLD, polygon(-0.16, -0.66, -1.15, -1.02, -1.15, -0.34))
    sketch.shade(GOLD, polygon(0.16, -0.66, 1.15, -1.02, 1.15, -0.34))
    sketch.body(PLASTER, polygon(-0.40, FOOT, -0.22, -0.46, 0.22, -0.46, 0.40, FOOT))
    sketch.shade(CLAY.shade, polygon(-0.30, 0.12, -0.26, -0.20, 0.26, -0.20, 0.30, 0.12))
    sketch.shade(CLAY.shade, polygon(-0.38, 0.72, -0.34, 0.42, 0.34, 0.42, 0.38, 0.72))
    sketch.body(GOLD, box(-0.24, -0.84, 0.48, 0.38))
    sketch.body(CLAY.shade, polygon(-0.34, -0.84, 0.0, -1.18, 0.34, -0.84))
  }

  private fun inn(sketch: Sketch) {
    sketch.house(-1.0, FOOT, 1.55, 1.35, CLAY)
    sketch.rod(WOOD, 0.10, line(0.82, FOOT, 0.82, -0.62))
    sketch.body(GOLD, box(0.52, -0.52, 0.58, 0.44))
  }

  /** Pick and hammer crossed: the chart symbol for a working. */
  private fun mine(sketch: Sketch) {
    sketch.rod(WOOD, 0.26, line(-0.78, 0.78, 0.52, -0.52))
    sketch.rod(WOOD, 0.26, line(0.78, 0.78, -0.52, -0.52))
    sketch.body(STEEL, polygon(0.12, -0.66, 0.40, -0.94, 0.94, -0.40, 0.66, -0.12))
    sketch.body(STEEL, curve(-1.05, -0.10, -0.86, -0.86, -0.10, -1.05, -0.62, -0.62))
  }

  private fun monument(sketch: Sketch) {
    sketch.body(STONE, polygon(-0.26, 0.50, -0.17, -0.82, 0.0, -1.08, 0.17, -0.82, 0.26, 0.50))
    sketch.shade(STONE_SHADE, polygon(0.02, 0.50, 0.02, -0.98, 0.14, -0.80, 0.22, 0.50))
    sketch.body(STONE, box(-0.62, 0.50, 1.24, FOOT - 0.50))
  }

  /** Two broken ends of wall with the building gone from between them. */
  private fun ruin(sketch: Sketch, stone: Int, shade: Int) {
    sketch.body(
      stone, polygon(-0.90, FOOT, -0.90, -0.72, -0.66, -0.48, -0.56, -0.62, -0.34, -0.10, -0.22, 0.10, -0.22, FOOT)
    )
    sketch.shade(shade, box(-0.44, 0.10, 0.16, FOOT - 0.16))
    sketch.body(stone, polygon(0.20, FOOT, 0.20, 0.22, 0.42, 0.02, 0.56, 0.10, 0.88, -0.44, 0.88, FOOT))
    sketch.shade(shade, box(0.66, 0.00, 0.16, FOOT - 0.06))
    sketch.line(line(-1.05, FOOT, 1.05, FOOT))
  }

  /** The same broken walls, blackened, with embers over them. */
  private fun ashRuin(sketch: Sketch) {
    ruin(sketch, SOOT, DARK)
    for ((x, y) in listOf(-0.12 to -0.62, 0.30 to -0.36, 0.52 to -0.92)) sketch.body(FLAME, disc(x, y, 0.15))
  }

  private fun tomb(sketch: Sketch) {
    sketch.body(MOSS, curve(-1.05, FOOT, -0.60, 0.42, 0.60, 0.42, 1.05, FOOT))
    sketch.body(STONE, arch(0.0, 0.62, 1.00, 1.55))
    sketch.shade(STONE_SHADE, box(0.26, -0.40, 0.16, 0.96))
    sketch.line(line(-0.28, -0.30, 0.14, -0.30))
    sketch.line(line(-0.28, 0.04, 0.14, 0.04))
  }

  /** Two swords crossed, hilts down: the oldest mark on any map for a field somebody died on. */
  private fun battlefield(sketch: Sketch) {
    for (side in listOf(-1.0, 1.0)) {
      sketch.body(
        STEEL,
        polygon(side * 0.56, 0.36, side * -0.78, -0.98, side * -1.06, -1.06, side * -0.98, -0.78, side * 0.36, 0.56)
      )
      sketch.rod(WOOD, 0.24, line(side * 0.55, 0.55, side * 0.86, 0.86))
      sketch.rod(GOLD, 0.22, line(side * 0.20, 0.74, side * 0.74, 0.20))
    }
  }

  private fun vent(sketch: Sketch) {
    sketch.body(SMOKE, disc(0.20, -0.98, 0.26))
    sketch.body(SMOKE, disc(-0.04, -0.70, 0.22))
    sketch.body(BASALT, polygon(-1.0, FOOT, -0.32, -0.42, 0.32, -0.42, 1.0, FOOT))
    sketch.shade(DARK, polygon(0.30, FOOT, 0.14, -0.36, 0.30, -0.36, 0.92, FOOT))
    sketch.shade(FLAME, polygon(-0.26, -0.40, 0.24, -0.40, 0.10, -0.08, 0.16, 0.34, -0.06, 0.62, -0.10, 0.10))
  }

  /** Flames of three heights over a pool: matched ones read as ears. */
  private fun lavaPool(sketch: Sketch) {
    sketch.body(FLAME, oval(0.0, 0.62, 1.0, 0.28))
    sketch.body(FLAME, flame(-0.50, 0.62, 1.00))
    sketch.body(FLAME, flame(0.56, 0.62, 0.86))
    sketch.body(FLAME, flame(0.02, 0.70, 1.75))
    sketch.shade(GOLD, flame(0.02, 0.66, 0.95))
  }

  /** A jagged star with a glow in it, unlike anything natural on the sheet. */
  private fun wound(sketch: Sketch) {
    val reach = doubleArrayOf(1.10, 0.40, 0.80, 0.36, 1.00, 0.42, 0.74, 0.34, 0.94, 0.38)
    sketch.body(VIOLET, spikes(reach, 1.0))
    sketch.shade(GLOW, spikes(reach, 0.46))
  }

  /** A capstone on two uprights. */
  private fun shrine(sketch: Sketch) {
    sketch.body(MOSS, curve(-1.05, FOOT, -0.60, 0.46, 0.60, 0.46, 1.05, FOOT))
    sketch.body(STONE, polygon(-0.70, 0.70, -0.62, -0.20, -0.28, -0.20, -0.24, 0.70))
    sketch.body(STONE, polygon(0.24, 0.70, 0.30, -0.20, 0.64, -0.20, 0.70, 0.70))
    sketch.body(STONE, polygon(-0.98, -0.18, -0.86, -0.62, 0.70, -0.70, 0.98, -0.22))
    sketch.shade(STONE_SHADE, polygon(-0.86, -0.24, -0.80, -0.36, 0.84, -0.40, 0.88, -0.27))
  }

  /** A standing stone with a carved face that is still worshipped. */
  private fun sanctuary(sketch: Sketch) {
    sketch.body(STONE, curve(-0.46, 0.62, -0.66, -1.30, 0.66, -1.30, 0.46, 0.62))
    sketch.shade(STONE_SHADE, curve(0.10, 0.58, 0.30, 0.10, 0.44, -0.70, 0.40, 0.58))
    sketch.shade(TEAL, disc(-0.16, -0.36, 0.12))
    sketch.shade(TEAL, disc(0.18, -0.36, 0.12))
    sketch.shade(TEAL, box(-0.17, 0.00, 0.36, 0.13))
    sketch.body(GOLD, oval(0.0, 0.68, 0.86, 0.20))
  }

  /** A crystal on a ring of stone. */
  private fun seal(sketch: Sketch) {
    sketch.body(STONE, oval(0.0, 0.52, 1.02, 0.36))
    sketch.body(STONE_SHADE, oval(0.0, 0.50, 0.62, 0.18))
    sketch.body(VIOLET, polygon(0.0, 0.54, -0.40, -0.26, 0.0, -1.12, 0.40, -0.26))
    sketch.shade(GLOW, polygon(-0.03, 0.34, -0.30, -0.26, -0.03, -0.92))
  }

  /** A compass star, the mark for somewhere worth going that is none of the above. */
  private fun star(sketch: Sketch) {
    sketch.body(GOLD, spikes(doubleArrayOf(1.10, 0.30, 1.10, 0.30, 1.10, 0.30, 1.10, 0.30), 1.0))
    sketch.shade(CLAY.shade, polygon(0.0, 0.0, 0.0, 0.92, 0.17, 0.20))
    sketch.shade(CLAY.shade, polygon(0.0, 0.0, 0.92, 0.0, 0.20, 0.17))
  }

  /** The colours of a roof in the light and in the shade. */
  private class Roof(val lit: Int, val shade: Int)

  /**
   * One symbol being put together, back to front.
   *
   * [draw] lays a soft halo of paper under the whole of it first. The ground can be a packed wood or a dark range,
   * and ink on ink is lost.
   */
  private class Sketch(private val palette: AtlasPalette, private val pen: Float) {

    /** [fill] is null for a mere line, and [penWidth] null for paint without an outline. */
    private class Part(val shape: Shape, val fill: Int?, val penWidth: Double?)

    private val parts = ArrayList<Part>()

    fun body(fill: Int, shape: Shape) {
      parts += Part(shape, fill, 0.0)
    }

    /** Paint inside a body drawn before, up to but not over its outline. */
    fun shade(fill: Int, shape: Shape) {
      parts += Part(shape, fill, null)
    }

    fun line(shape: Shape) {
      parts += Part(shape, null, 0.0)
    }

    /** A bar [width] across: a handle, a blade, a pole. */
    fun rod(fill: Int, width: Double, shape: Shape) {
      body(fill, BasicStroke(width.toFloat(), BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND).createStrokedShape(shape))
    }

    /** A house seen from its corner: a gable to the left and the long side of the roof to the right. */
    fun house(left: Double, foot: Double, width: Double, height: Double, roof: Roof) {
      val gable = left + width * 0.44
      val right = left + width
      val eaves = foot - height * 0.46
      val ridge = foot - height
      val peak = left + width * 0.22

      body(PLASTER, polygon(left, foot, left, eaves, peak, ridge, gable, eaves, gable, foot))
      body(PLASTER_SHADE, box(gable, eaves, right - gable, foot - eaves))
      body(roof.lit, polygon(peak, ridge, right - width * 0.16, ridge, right, eaves, gable, eaves))
      val drip = eaves - height * 0.12
      shade(roof.shade, polygon(gable, eaves, gable - width * 0.05, drip, right - width * 0.03, drip, right, eaves))
    }

    /** A tower of stone round [x], under a pointed roof [roofHeight] high. */
    fun tower(x: Double, foot: Double, width: Double, height: Double, roofHeight: Double, roof: Roof) {
      val half = width / 2.0
      val eaves = foot - height

      body(STONE, box(x - half, eaves, width, height))
      shade(STONE_SHADE, box(x + half * 0.25, eaves + 0.04, half * 0.55, height - 0.08))
      body(roof.lit, polygon(x - half * 1.35, eaves, x, eaves - roofHeight, x + half * 1.35, eaves))
      val hem = eaves - 0.04
      shade(roof.shade, polygon(x + half * 0.15, hem, x + half * 0.05, eaves - roofHeight * 0.72, x + half * 0.95, hem))
    }

    /** A wall from [left] to [right] with [teeth] merlons, each [tooth] high, on top. */
    fun battlements(left: Double, right: Double, top: Double, foot: Double, tooth: Double, teeth: Int) {
      val wall = Path2D.Double()
      wall.moveTo(left, foot)
      val step = (right - left) / (teeth * 2 - 1)
      for (i in 0 until teeth * 2 - 1) {
        val y = if (i % 2 == 0) top - tooth else top
        wall.lineTo(left + i * step, y)
        wall.lineTo(left + (i + 1) * step, y)
      }
      wall.lineTo(right, foot)
      wall.closePath()
      body(STONE, wall)
    }

    fun draw(g: Graphics2D, x: Double, y: Double, radius: Double) {
      val place = AffineTransform(radius, 0.0, 0.0, radius, x, y)
      val placed = parts.map { Part(place.createTransformedShape(it.shape), it.fill, it.penWidth) }

      g.color = WaterInk.rgba(palette.paper, HALO_ALPHA)
      g.stroke = BasicStroke(pen + HALO_PIXELS * 2f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND)
      for (part in placed) if (part.penWidth != null) g.draw(part.shape)

      g.stroke = BasicStroke(pen, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND)
      for (part in placed) {
        if (part.fill != null) {
          g.color = Color(palette.paint(part.fill))
          g.fill(part.shape)
        }
        if (part.penWidth != null) {
          g.color = Color(palette.ink)
          g.draw(part.shape)
        }
      }
    }
  }

  private fun polygon(vararg points: Double): Path2D {
    val path = Path2D.Double()
    path.moveTo(points[0], points[1])
    for (i in 2 until points.size step 2) path.lineTo(points[i], points[i + 1])
    path.closePath()
    return path
  }

  private fun line(fromX: Double, fromY: Double, toX: Double, toY: Double): Path2D {
    val path = Path2D.Double()
    path.moveTo(fromX, fromY)
    path.lineTo(toX, toY)
    return path
  }

  /** From the first point to the last by way of the two between, and straight back. */
  private fun curve(
    x0: Double, y0: Double, x1: Double, y1: Double, x2: Double, y2: Double, x3: Double, y3: Double
  ): Path2D {
    val path = Path2D.Double()
    path.moveTo(x0, y0)
    path.curveTo(x1, y1, x2, y2, x3, y3)
    path.closePath()
    return path
  }

  private fun box(x: Double, y: Double, width: Double, height: Double): Rectangle2D {
    return Rectangle2D.Double(x, y, width, height)
  }

  private fun oval(x: Double, y: Double, halfWidth: Double, halfHeight: Double): Ellipse2D {
    return Ellipse2D.Double(x - halfWidth, y - halfHeight, halfWidth * 2.0, halfHeight * 2.0)
  }

  private fun disc(x: Double, y: Double, radius: Double): Ellipse2D {
    return oval(x, y, radius, radius)
  }

  /** A door, or a headstone: upright sides under a round top. */
  private fun arch(x: Double, foot: Double, width: Double, height: Double): Path2D {
    val half = width / 2.0
    val spring = foot - height + half
    val path = Path2D.Double()
    path.moveTo(x - half, foot)
    path.lineTo(x - half, spring)
    path.curveTo(x - half, spring - half * 1.33, x + half, spring - half * 1.33, x + half, spring)
    path.lineTo(x + half, foot)
    path.closePath()
    return path
  }

  private fun flame(x: Double, foot: Double, height: Double): Path2D {
    val path = Path2D.Double()
    path.moveTo(x, foot)
    path.quadTo(x + height * 0.36, foot - height * 0.34, x + height * 0.04, foot - height)
    path.quadTo(x - height * 0.32, foot - height * 0.42, x, foot)
    path.closePath()
    return path
  }

  /** A star whose corners lie at each of [reach] in turn, clockwise from the top. */
  private fun spikes(reach: DoubleArray, scale: Double): Path2D {
    val points = DoubleArray(reach.size * 2)
    for (i in reach.indices) {
      val angle = i * Math.PI * 2.0 / reach.size - Math.PI / 2.0
      points[i * 2] = cos(angle) * reach[i] * scale
      points[i * 2 + 1] = sin(angle) * reach[i] * scale
    }
    return polygon(*points)
  }

  private const val FOOT = 0.85

  private const val SETTLEMENT_PEN = 1.05f
  private const val SITE_PEN = 0.95f

  private const val HALO_ALPHA = 0.60
  private const val HALO_PIXELS = 1.0f

  private val CLAY = Roof(lit = Colors.rgb(206, 98, 62), shade = Colors.rgb(150, 62, 40))
  private val SLATE = Roof(lit = Colors.rgb(112, 134, 156), shade = Colors.rgb(74, 92, 114))
  private val STRAW = Roof(lit = Colors.rgb(214, 168, 88), shade = Colors.rgb(160, 114, 54))

  private val PLASTER = Colors.rgb(248, 238, 214)
  private val PLASTER_SHADE = Colors.rgb(222, 204, 170)
  private val STONE = Colors.rgb(212, 206, 194)
  private val STONE_SHADE = Colors.rgb(160, 154, 146)
  private val SOOT = Colors.rgb(128, 118, 112)
  private val DARK = Colors.rgb(72, 56, 44)
  private val WOOD = Colors.rgb(150, 100, 56)
  private val STEEL = Colors.rgb(204, 214, 222)
  private val GOLD = Colors.rgb(240, 192, 76)
  private val MOSS = Colors.rgb(132, 158, 92)
  private val FLAME = Colors.rgb(236, 112, 40)
  private val SMOKE = Colors.rgb(226, 220, 212)
  private val BASALT = Colors.rgb(134, 110, 98)
  private val VIOLET = Colors.rgb(148, 82, 176)
  private val GLOW = Colors.rgb(232, 178, 244)
  private val TEAL = Colors.rgb(46, 126, 128)
}
