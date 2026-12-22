package net.bestia.zone.cartography.render

import net.bestia.worldgen.core.GenRng
import net.bestia.worldgen.render.Colors
import java.awt.BasicStroke
import java.awt.Color
import java.awt.GradientPaint
import java.awt.Graphics2D
import java.awt.Paint
import java.awt.Shape
import java.awt.geom.Ellipse2D
import java.awt.geom.Line2D
import java.awt.geom.Path2D
import kotlin.math.pow

/**
 * The symbols themselves: what a mountain, a wood or a marsh looks like on the paper.
 *
 * Every glyph is drawn in a local frame with its origin at the symbol's *foot*, x to the right and negative y up
 * the page. Anchored at the foot, peaks of different heights stand on the same ground.
 *
 * The light comes from the upper left on every one of them, which is what makes a sheet of small marks read as
 * one landscape. Bodies are opaque, so a nearer symbol covers the one behind it instead of both showing through.
 */
object Glyphs {

  fun draw(g: Graphics2D, glyph: Glyph, palette: AtlasPalette) {
    val saved = g.transform

    g.translate(glyph.x, glyph.y)
    if (glyph.lean != 0.0) g.rotate(glyph.lean)

    when (glyph.kind) {
      GlyphKind.MOUNTAIN -> peak(g, glyph, palette)
      GlyphKind.HILL -> hill(g, glyph, palette)
      GlyphKind.CONIFER -> conifer(g, glyph, palette)
      GlyphKind.BROADLEAF -> broadleaf(g, glyph, palette)
      GlyphKind.PALM -> palm(g, glyph, palette)
      GlyphKind.MARSH -> marsh(g, glyph, palette)
      GlyphKind.DUNE -> dune(g, glyph, palette)
      GlyphKind.ICE -> ice(g, glyph, palette)
      GlyphKind.GRASS -> grass(g, glyph, palette)
      GlyphKind.SCRUB -> scrub(g, glyph, palette)
      GlyphKind.ROCK -> rock(g, glyph, palette)
      GlyphKind.HUMMOCK -> hummock(g, glyph, palette)
    }

    g.transform = saved
  }

  /**
   * A peak: a jagged skyline, a lit and a shaded face meeting along a crooked spine, and strokes down the shade.
   *
   * Both faces fade out at the foot. A range stands on ground of every colour, and a closed base line under each
   * peak makes it a tent pitched there.
   */
  private fun peak(g: Graphics2D, glyph: Glyph, palette: AtlasPalette) {
    val w = glyph.size
    val h = w * GlyphKind.MOUNTAIN.aspect
    val summit = Point(centred(glyph, 1) * SUMMIT_SKEW * w, -h)

    val left = flank(glyph, Point(-w, 0.0), summit, 10)
    val right = flank(glyph, Point(w, 0.0), summit, 20)
    val spine = spine(glyph, summit, w, h)

    val lit = Colors.mix(palette.paper, palette.land, LIT_ROCK_TINT)
    val shade = Colors.mix(palette.ink, palette.land, SHADED_ROCK_LIFT)
    g.paint = fadingAtFoot(lit, h)
    g.fill(between(left, spine))
    g.paint = fadingAtFoot(shade, h)
    g.fill(between(right, spine))

    if (glyph.snow) snowCap(g, palette, left, right, spine)

    g.stroke = pen(w * FACE_LINE_WEIGHT)
    g.paint = fadingAtFoot(palette.ink, h, FACE_LINE_ALPHA)
    for (i in 1..SHADE_STROKES) {
      val from = along(right, 1.0 - i.toDouble() / (SHADE_STROKES + 1))
      val fall = h * (0.20 + 0.16 * unit(glyph, 30 + i))
      g.draw(Line2D.Double(from.x, from.y, from.x - w * 0.05, minOf(from.y + fall, 0.0)))
    }
    for (i in 1..LIT_CREASES) {
      val from = along(spine, i * 0.27)
      val run = w * (0.13 + 0.12 * unit(glyph, 40 + i))
      g.draw(Line2D.Double(from.x, from.y, from.x - run, from.y + run * 1.25))
    }

    g.stroke = pen((w * SKYLINE_WEIGHT).coerceAtMost(MAX_SKYLINE_PEN))
    g.paint = fadingAtFoot(palette.ink, h, OUTLINE_ALPHA)
    g.draw(line(left))
    g.draw(line(right))
  }

  /** From [foot] up to [summit]: steeper towards the top, and jagged, as bare rock is. */
  private fun flank(glyph: Glyph, foot: Point, summit: Point, salt: Int): List<Point> {
    val points = ArrayList<Point>(FLANK_STEPS + 1)
    for (step in 0..FLANK_STEPS) {
      val t = step.toDouble() / FLANK_STEPS
      val jag = if (step == 0 || step == FLANK_STEPS) 0.0 else centred(glyph, salt + step) * FLANK_JAG * glyph.size
      points += Point(
        foot.x + (summit.x - foot.x) * t.pow(FLANK_HOLLOW),
        foot.y + (summit.y - foot.y) * t + jag
      )
    }
    return points
  }

  /** The line between light and shade, from the summit down to the foot, swinging from side to side. */
  private fun spine(glyph: Glyph, summit: Point, w: Double, h: Double): List<Point> {
    val points = arrayListOf(summit)
    for (step in 1..SPINE_STEPS) {
      val t = step.toDouble() / SPINE_STEPS
      val swing = if (step % 2 == 0) -1.0 else 1.0
      val x = summit.x + swing * w * SPINE_SWING * (0.5 + unit(glyph, 50 + step)) * (0.4 + t)
      points += Point(x, -h * (1.0 - t))
    }
    return points
  }

  /** Snow over the upper part of both faces, its lower edge ragged where it runs down the gullies. */
  private fun snowCap(
    g: Graphics2D, palette: AtlasPalette, left: List<Point>, right: List<Point>, spine: List<Point>
  ) {
    val summit = spine.first()
    val middle = along(spine, SNOW_DEPTH * 1.25)

    for ((face, tone) in listOf(left to palette.ice, right to Colors.mix(palette.ice, palette.waterInk, SNOW_SHADE))) {
      val edge = along(face, 1.0 - SNOW_DEPTH)
      val gully = Point((edge.x + middle.x) / 2.0, minOf(edge.y, middle.y) + (summit.y - middle.y) * 0.22)
      val cap = Path2D.Double()
      cap.moveTo(summit.x, summit.y)
      for (t in listOf(1.0 - SNOW_DEPTH / 2.0, 1.0 - SNOW_DEPTH)) along(face, t).let { cap.lineTo(it.x, it.y) }
      cap.lineTo(gully.x, gully.y)
      cap.lineTo(middle.x, middle.y)
      cap.closePath()
      g.color = Color(tone)
      g.fill(cap)
    }
  }

  /** A rounded rise, or two behind each other: strokes down the shaded side, and no line where it meets the ground. */
  private fun hill(g: Graphics2D, glyph: Glyph, palette: AtlasPalette) {
    val w = glyph.size
    val h = w * GlyphKind.HILL.aspect

    if (glyph.twin) {
      val side = if (unit(glyph, 2) < 0.5) -1.0 else 1.0
      hump(g, palette, side * w * TWIN_HILL_OFFSET, w * TWIN_HILL_WIDTH, h * 0.95)
    }
    hump(g, palette, 0.0, w, h)
  }

  private fun hump(g: Graphics2D, palette: AtlasPalette, x: Double, w: Double, h: Double) {
    val body = Path2D.Double()
    body.moveTo(x - w, 0.0)
    body.curveTo(x - w * 0.60, -h * 0.95, x + w * 0.10, -h * 1.60, x + w, 0.0)

    g.paint = fadingAtFoot(Colors.mix(palette.land, palette.forest, HILL_GREEN), h)
    g.fill(body)
    g.paint = fadingAtFoot(palette.ink, h, OUTLINE_ALPHA * 0.85)
    g.stroke = pen(w * HILL_LINE_WEIGHT)
    g.draw(body)

    g.paint = fadingAtFoot(palette.ink, h, HILL_SHADE_ALPHA)
    g.stroke = pen(w * HILL_LINE_WEIGHT * 0.7)
    for (i in 0 until HILL_STROKES) {
      val from = x + w * (0.16 + 0.20 * i)
      g.draw(Line2D.Double(from, -h * (0.86 - 0.19 * i), from + w * 0.10, -h * (0.42 - 0.12 * i)))
    }
  }

  /** A fir: three skirts of needles, the right half in shade. */
  private fun conifer(g: Graphics2D, glyph: Glyph, palette: AtlasPalette) {
    val w = glyph.size * CONIFER_WIDTH
    val h = glyph.size * GlyphKind.CONIFER.aspect
    val tone = varied(glyph, palette.needles, palette)

    g.color = color(palette.ink, SHADOW_ALPHA)
    g.fill(oval(w * 0.25, -h * 0.02, w * 0.95, w * 0.30))

    g.color = Color(Colors.mix(tone, palette.ink, CROWN_RIM))
    g.fill(fir(w, h, -w, w))
    g.color = Color(tone)
    g.fill(fir(w * 0.72, h * 0.90, -w, w * 0.12))
  }

  /** The outline of a fir of half-width [w] and height [h], cut off left of [fromX] and right of [toX]. */
  private fun fir(w: Double, h: Double, fromX: Double, toX: Double): Path2D {
    val skirts = ArrayList<Point>()
    for (tier in 1..CONIFER_TIERS) {
      val low = -h * (1.0 - tier.toDouble() / CONIFER_TIERS * 0.90)
      val reach = w * (0.35 + 0.65 * tier / CONIFER_TIERS)
      skirts += Point(reach, low)
      if (tier < CONIFER_TIERS) skirts += Point(reach * CONIFER_NOTCH, low)
    }

    val crown = Path2D.Double()
    crown.moveTo(0.0.coerceIn(fromX, toX), -h)
    for (point in skirts) crown.lineTo(point.x.coerceIn(fromX, toX), point.y)
    for (point in skirts.asReversed()) crown.lineTo((-point.x).coerceIn(fromX, toX), point.y)
    crown.closePath()
    return crown
  }

  /**
   * A leafy tree: a dark crown of three lobes on a stub of trunk, and the same crown again, smaller and lit, set
   * into it towards the light.
   *
   * Fills only. A crown is about seven pixels across, where a stroked ring takes as much room as what it rings.
   */
  private fun broadleaf(g: Graphics2D, glyph: Glyph, palette: AtlasPalette) {
    val r = glyph.size
    val tone = varied(glyph, palette.crown, palette)
    val top = centred(glyph, 3) * r * 0.5
    val lift = r * (1.0 + 0.3 * unit(glyph, 4))

    g.color = color(palette.ink, SHADOW_ALPHA)
    g.fill(oval(r * 0.35, r * 0.02, r * 0.95, r * 0.34))

    g.color = Color(Colors.mix(tone, palette.ink, CROWN_RIM))
    g.fill(
      clump(
        oval(0.0, -r * 0.15, r * 0.15, r * 0.36),
        oval(-r * 0.44, -r * 0.66, r * 0.60, r * 0.54),
        oval(r * 0.44, -r * 0.66, r * 0.60, r * 0.54),
        oval(top, -r * 0.15 - lift, r * 0.68, r * 0.62)
      )
    )

    g.color = Color(tone)
    g.fill(
      clump(
        oval(-r * 0.50, -r * 0.76, r * 0.44, r * 0.36),
        oval(r * 0.34, -r * 0.76, r * 0.44, r * 0.34),
        oval(top - r * 0.08, -r * 0.24 - lift, r * 0.50, r * 0.44)
      )
    )

    g.color = Color(Colors.mix(tone, palette.paper, CROWN_GLINT))
    g.fill(oval(top - r * 0.22, -r * 0.40 - lift, r * 0.24, r * 0.19))
  }

  private fun palm(g: Graphics2D, glyph: Glyph, palette: AtlasPalette) {
    val w = glyph.size
    val h = w * GlyphKind.PALM.aspect
    val bend = centred(glyph, 5) * w * PALM_BEND

    val trunk = Path2D.Double()
    trunk.moveTo(0.0, 0.0)
    trunk.quadTo(bend * 0.5, -h * 0.55, bend, -h)
    g.color = Color(Colors.mix(palette.roadInk, palette.ink, 0.3))
    g.stroke = pen(w * 0.22)
    g.draw(trunk)

    g.color = Color(Colors.mix(varied(glyph, palette.crown, palette), palette.ink, 0.25))
    g.stroke = pen(w * 0.30)
    for (i in 0 until PALM_FRONDS) {
      val spread = (i.toDouble() / (PALM_FRONDS - 1) - 0.5) * 2.0
      val frond = Path2D.Double()
      frond.moveTo(bend, -h)
      val droop = w * (0.10 + 0.25 * spread * spread)
      frond.quadTo(bend + spread * w * 0.7, -h - w * 0.45, bend + spread * w * 1.15, -h + droop)
      g.draw(frond)
    }
  }

  /** Reeds fanning out of a strip of open water. */
  private fun marsh(g: Graphics2D, glyph: Glyph, palette: AtlasPalette) {
    val w = glyph.size

    g.stroke = pen(w * 0.17)
    g.color = color(palette.waterInk, MARSH_WATER_ALPHA)
    g.draw(Line2D.Double(-w, w * 0.10, w * 0.25, w * 0.10))
    g.draw(Line2D.Double(-w * 0.15, w * 0.42, w * 0.95, w * 0.42))

    g.color = Color(Colors.mix(palette.crown, palette.ink, REED_INK))
    for (i in 0 until REEDS) {
      val fan = (i.toDouble() / (REEDS - 1) - 0.5) * 2.0
      val tall = w * (1.0 - 0.35 * fan * fan + 0.3 * centred(glyph, 7 + i))
      val reed = Path2D.Double()
      reed.moveTo(fan * w * 0.20, 0.0)
      reed.quadTo(fan * w * 0.25, -tall * 0.6, fan * w * 0.75, -tall)
      g.draw(reed)
    }
  }

  /** A crescent of sand: a sunlit back, and the slip face behind its crest in shade. */
  private fun dune(g: Graphics2D, glyph: Glyph, palette: AtlasPalette) {
    val w = glyph.size * DUNE_WIDTH
    val h = w * GlyphKind.DUNE.aspect * 1.7

    val lee = Path2D.Double()
    lee.moveTo(-w * 0.10, -h)
    lee.quadTo(w * 0.55, -h * 0.75, w, 0.0)
    lee.quadTo(w * 0.35, -h * 0.10, -w * 0.10, -h)
    g.color = color(palette.roadInk, DUNE_SHADE_ALPHA)
    g.fill(lee)

    val crest = Path2D.Double()
    crest.moveTo(-w, 0.0)
    crest.quadTo(-w * 0.55, -h * 0.85, -w * 0.10, -h)
    crest.quadTo(w * 0.55, -h * 0.75, w, 0.0)
    g.color = color(palette.roadInk, DUNE_LINE_ALPHA)
    g.stroke = pen(w * 0.15)
    g.draw(crest)
  }

  /** A block of broken ice, its right side in blue shade. */
  private fun ice(g: Graphics2D, glyph: Glyph, palette: AtlasPalette) {
    val w = glyph.size * ICE_WIDTH
    val h = w * (0.55 + 0.45 * unit(glyph, 12))
    val ridge = centred(glyph, 13) * w * 0.6

    g.color = Color(palette.ice)
    g.fill(shape(-w * 0.8, 0.0, -w * 0.4, -h * 0.7, ridge, -h, ridge + w * 0.12, 0.0))
    g.color = Color(Colors.mix(palette.ice, palette.waterInk, ICE_SHADE))
    g.fill(shape(ridge, -h, w * 0.8, -h * 0.25, w * 0.65, 0.0, ridge + w * 0.12, 0.0))
  }

  /** A tussock: a few blades springing from one root. */
  private fun grass(g: Graphics2D, glyph: Glyph, palette: AtlasPalette) {
    val w = glyph.size
    val h = w * GlyphKind.GRASS.aspect

    g.color = color(Colors.mix(palette.crown, palette.ink, GRASS_INK), OPEN_GROUND_ALPHA)
    g.stroke = pen(w * 0.14)
    for (i in 0 until GRASS_BLADES) {
      val fan = (i.toDouble() / (GRASS_BLADES - 1) - 0.5) * 2.0
      val tall = h * (0.7 + 0.3 * unit(glyph, 10 + i))
      val blade = Path2D.Double()
      blade.moveTo(fan * w * 0.10, 0.0)
      blade.quadTo(fan * w * 0.25, -tall * 0.7, fan * w * 0.85, -tall)
      g.draw(blade)
    }
  }

  /** A low bush: drawn like a tree's crown, but resting on the ground and wider than it is high. */
  private fun scrub(g: Graphics2D, glyph: Glyph, palette: AtlasPalette) {
    val w = glyph.size * SCRUB_WIDTH
    val h = w * GlyphKind.SCRUB.aspect * 1.25
    val top = centred(glyph, 3) * w * 0.4
    val tone = varied(glyph, Colors.mix(palette.crown, palette.land, SCRUB_DRYNESS), palette)

    g.color = Color(Colors.mix(tone, palette.ink, CROWN_RIM))
    g.fill(
      clump(
        oval(-w * 0.52, -h * 0.36, w * 0.48, h * 0.44),
        oval(top, -h * 0.60, w * 0.52, h * 0.60),
        oval(w * 0.54, -h * 0.30, w * 0.46, h * 0.38)
      )
    )
    g.color = Color(tone)
    g.fill(
      clump(
        oval(-w * 0.56, -h * 0.46, w * 0.30, h * 0.26),
        oval(top - w * 0.06, -h * 0.74, w * 0.36, h * 0.38)
      )
    )
  }

  /** A boulder: angular where a bush is round, with one lit and one shaded face. */
  private fun rock(g: Graphics2D, glyph: Glyph, palette: AtlasPalette) {
    val w = glyph.size * ROCK_WIDTH
    val h = w * (0.75 + 0.35 * unit(glyph, 12))
    val top = centred(glyph, 13) * w * 0.4

    g.color = Color(Colors.mix(palette.ink, palette.land, STONE_SHADE_LIFT))
    g.fill(shape(-w, 0.0, -w * 0.68, -h * 0.75, top, -h, w * 0.75, -h * 0.6, w, 0.0))
    g.color = Color(Colors.mix(palette.paper, palette.land, STONE_TINT))
    g.fill(shape(-w * 0.80, -h * 0.10, -w * 0.55, -h * 0.68, top - w * 0.05, -h * 0.88, top + w * 0.15, -h * 0.10))
  }

  /** Two low mounds: the ground itself, where nothing grows tall enough to draw. */
  private fun hummock(g: Graphics2D, glyph: Glyph, palette: AtlasPalette) {
    val w = glyph.size
    val h = w * GlyphKind.HUMMOCK.aspect

    for ((x, half) in listOf(-w * 0.45 to w * 0.55, w * 0.52 to w * 0.42)) {
      val mound = Path2D.Double()
      mound.moveTo(x - half, 0.0)
      mound.quadTo(x - half * 0.1, -h * 2.1 * half / (w * 0.55), x + half, 0.0)
      g.color = color(palette.paper, 0.35)
      g.fill(mound)
      g.color = color(palette.ink, OPEN_GROUND_ALPHA * 0.8)
      g.stroke = pen(w * 0.14)
      g.draw(mound)
    }
  }

  private data class Point(val x: Double, val y: Double)

  /** The point a share [t] of the way along [points], counted in points and not in length. */
  private fun along(points: List<Point>, t: Double): Point {
    val at = t.coerceIn(0.0, 1.0) * (points.size - 1)
    val from = points[at.toInt()]
    val to = points[minOf(at.toInt() + 1, points.size - 1)]
    val rest = at - at.toInt()
    return Point(from.x + (to.x - from.x) * rest, from.y + (to.y - from.y) * rest)
  }

  private fun line(points: List<Point>): Path2D {
    val path = Path2D.Double()
    for ((i, point) in points.withIndex()) {
      if (i == 0) path.moveTo(point.x, point.y) else path.lineTo(point.x, point.y)
    }
    return path
  }

  /** The face between a [flank], which climbs to the summit, and the [spine], which comes down from it. */
  private fun between(flank: List<Point>, spine: List<Point>): Path2D {
    val face = line(flank + spine)
    face.closePath()
    return face
  }

  private fun shape(vararg coordinates: Double): Path2D {
    val path = line(coordinates.toList().chunked(2) { (x, y) -> Point(x, y) })
    path.closePath()
    return path
  }

  private fun oval(x: Double, y: Double, halfWidth: Double, halfHeight: Double): Ellipse2D {
    return Ellipse2D.Double(x - halfWidth, y - halfHeight, halfWidth * 2.0, halfHeight * 2.0)
  }

  /** Overlapping [parts] as one shape, which is filled in one go and shows no edges inside. */
  private fun clump(vararg parts: Shape): Path2D {
    val whole = Path2D.Double(Path2D.WIND_NON_ZERO)
    for (part in parts) whole.append(part, false)
    return whole
  }

  /** [rgb] over the symbol, running out to nothing over its lowest part. */
  private fun fadingAtFoot(rgb: Int, height: Double, alpha: Double = 1.0): Paint {
    return GradientPaint(
      0f, (-height * FOOT_FADE).toFloat(), color(rgb, alpha),
      0f, 0f, color(rgb, 0.0)
    )
  }

  /** Each plant a little lighter or darker than the next, so a wood is many trees and not one pattern. */
  private fun varied(glyph: Glyph, tone: Int, palette: AtlasPalette): Int {
    val shift = centred(glyph, 60) * 2.0
    return if (shift > 0.0) {
      Colors.mix(tone, palette.forest, shift * TONE_VARIETY * 1.6)
    } else {
      Colors.mix(tone, palette.ink, -shift * TONE_VARIETY)
    }
  }

  private fun pen(width: Double): BasicStroke {
    return BasicStroke(width.toFloat().coerceAtLeast(MIN_PEN), BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND)
  }

  private fun color(rgb: Int, alpha: Double): Color {
    return Color(Colors.red(rgb), Colors.green(rgb), Colors.blue(rgb), (alpha * 255).toInt().coerceIn(0, 255))
  }

  /** A stable `[0,1)` draw from a glyph's variant, so shape choices are reproducible per position. */
  private fun unit(glyph: Glyph, index: Int): Double {
    return GenRng.hashUnit(glyph.variant, index.toLong())
  }

  private fun centred(glyph: Glyph, index: Int): Double {
    return unit(glyph, index) - 0.5
  }

  private const val MIN_PEN = 0.55f
  private const val OUTLINE_ALPHA = 0.85

  /** Share of a symbol's height over which it fades into the ground. */
  private const val FOOT_FADE = 0.34

  private const val SUMMIT_SKEW = 0.40
  private const val FLANK_STEPS = 5

  /** Under one, a flank is hollow: shallow at the foot and steep at the summit. */
  private const val FLANK_HOLLOW = 0.82
  private const val FLANK_JAG = 0.17
  private const val SPINE_STEPS = 5
  private const val SPINE_SWING = 0.13

  /** The two faces: warm paper in the light, brown rock in the shade. Black there reads as a hole in the map. */
  private const val LIT_ROCK_TINT = 0.45
  private const val SHADED_ROCK_LIFT = 0.48

  private const val SKYLINE_WEIGHT = 0.11
  private const val MAX_SKYLINE_PEN = 1.7
  private const val FACE_LINE_WEIGHT = 0.05
  private const val FACE_LINE_ALPHA = 0.55
  private const val SHADE_STROKES = 5
  private const val LIT_CREASES = 2

  /** Share of a peak's height that is under snow. */
  private const val SNOW_DEPTH = 0.36
  private const val SNOW_SHADE = 0.32

  private const val TWIN_HILL_OFFSET = 0.85
  private const val TWIN_HILL_WIDTH = 0.80

  /** How far a hill with a twin reaches from its middle, in half-widths. */
  const val TWIN_HILL_REACH = TWIN_HILL_OFFSET + TWIN_HILL_WIDTH
  private const val HILL_GREEN = 0.30
  private const val HILL_SHADE_ALPHA = 0.60
  private const val HILL_STROKES = 3
  private const val HILL_LINE_WEIGHT = 0.12

  /** How far a crown's rim and shade go towards ink, and its glint towards paper. */
  private const val CROWN_RIM = 0.52
  private const val CROWN_GLINT = 0.30
  private const val SHADOW_ALPHA = 0.20
  private const val TONE_VARIETY = 0.22

  private const val CONIFER_WIDTH = 0.92
  private const val CONIFER_TIERS = 3
  private const val CONIFER_NOTCH = 0.55

  private const val PALM_BEND = 0.55
  private const val PALM_FRONDS = 5

  private const val REEDS = 4
  private const val REED_INK = 0.38
  private const val MARSH_WATER_ALPHA = 0.55

  private const val DUNE_WIDTH = 1.35
  private const val DUNE_SHADE_ALPHA = 0.42
  private const val DUNE_LINE_ALPHA = 0.60

  private const val ICE_WIDTH = 1.3
  private const val ICE_SHADE = 0.45

  /** Open ground is the commonest cover there is: at a tree's weight its marks would drown the woods and ranges. */
  private const val OPEN_GROUND_ALPHA = 0.60
  private const val GRASS_BLADES = 4
  private const val GRASS_INK = 0.45
  private const val SCRUB_WIDTH = 0.98
  private const val SCRUB_DRYNESS = 0.30
  private const val ROCK_WIDTH = 0.95
  private const val STONE_TINT = 0.55
  private const val STONE_SHADE_LIFT = 0.45
}
