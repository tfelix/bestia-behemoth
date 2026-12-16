package net.bestia.zone.cartography.render.trail

import net.bestia.worldgen.fields.Noise
import net.bestia.worldgen.render.Viewport
import net.bestia.worldgen.vector.Vec2d
import java.awt.BasicStroke
import java.awt.Color
import java.awt.Graphics2D
import java.awt.geom.Line2D
import java.awt.geom.Path2D
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * The coastline with its water lines, lakes and rivers, all in one blue so water reads as one system.
 *
 * Water lines are the old engraver's trick for marking which side of a coast is sea: broken lines that follow
 * the shore out into the water, closer and fuller near the land, sparser further out. Their breaks come from
 * noise over **world** position, so a line keeps its gaps where they are as the map pans.
 */
internal object WaterwayInk {

  private const val COAST_WIDTH = 1.2f
  private const val LAKE_SHORE_WIDTH = 1.0f
  private const val MIN_RIVER_PIXELS = 0.9

  /** Each water line: distance from the shore in pixels, how much of it is drawn (-1 all .. 1 none), its ink. */
  private val WATER_LINES = listOf(
    Triple(4.0, -0.55, 0.9),
    Triple(8.5, -0.25, 0.75),
    Triple(14.0, 0.0, 0.6),
    Triple(21.0, 0.18, 0.45),
    Triple(29.0, 0.32, 0.32),
  )
  private const val WATER_LINE_WIDTH = 0.85f
  private const val WATER_LINE_BREAK_METRES = 420.0
  private const val WATER_LINE_SALT = 0x3a7e1L

  fun draw(g: Graphics2D, view: Viewport, scene: TrailScene, fields: TrailFields) {
    waterLines(g, fields)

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
    for (river in scene.rivers) river(g, view, river, fields)
  }

  private fun waterLines(g: Graphics2D, fields: TrailFields) {
    val fromShore = distanceFromShore(fields)
    g.stroke = BasicStroke(WATER_LINE_WIDTH, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND)

    WATER_LINES.forEachIndexed { ring, (distance, sparseness, alpha) ->
      g.color = Color(TrailPalette.waterInk.red, TrailPalette.waterInk.green, TrailPalette.waterInk.blue, (alpha * 255).roundToInt())
      for (line in Isolines.trace(fromShore, fields.width, fields.height, distance)) {
        for (run in drawnRuns(fields, line, WATER_LINE_SALT + ring, sparseness)) g.draw(run)
      }
    }
  }

  /** The stretches of a water line its noise keeps: breaks are where the noise sinks below [sparseness]. */
  private fun drawnRuns(fields: TrailFields, line: Isolines.Line, seed: Long, sparseness: Double): List<Path2D.Double> {
    val runs = ArrayList<Path2D.Double>()
    var run: Path2D.Double? = null
    for (k in 0 until line.size) {
      val wx = fields.view.worldX(0) + line.xs[k] * fields.view.metresPerPixel
      val wy = fields.view.worldY(0) - line.ys[k] * fields.view.metresPerPixel
      val keep = Noise.gradient2d(seed, wx / WATER_LINE_BREAK_METRES, wy / WATER_LINE_BREAK_METRES) > sparseness

      if (!keep) {
        run = null
        continue
      }
      if (run == null) {
        run = Path2D.Double().apply { moveTo(line.xs[k], line.ys[k]) }
        runs.add(run)
      } else {
        run.lineTo(line.xs[k], line.ys[k])
      }
    }
    return runs
  }

  /** Pixels from the nearest land, for sea pixels; zero on land. A two-pass chamfer, then softened once. */
  private fun distanceFromShore(fields: TrailFields): FloatArray {
    val w = fields.width
    val h = fields.height
    val far = (w + h).toFloat()
    val d = FloatArray(w * h) { if (fields.isSea(it)) far else 0f }
    val diagonal = sqrt(2.0).toFloat()

    for (y in 0 until h) {
      for (x in 0 until w) {
        val i = y * w + x
        if (x > 0) d[i] = minOf(d[i], d[i - 1] + 1f)
        if (y > 0) {
          d[i] = minOf(d[i], d[i - w] + 1f)
          if (x > 0) d[i] = minOf(d[i], d[i - w - 1] + diagonal)
          if (x < w - 1) d[i] = minOf(d[i], d[i - w + 1] + diagonal)
        }
      }
    }
    for (y in h - 1 downTo 0) {
      for (x in w - 1 downTo 0) {
        val i = y * w + x
        if (x < w - 1) d[i] = minOf(d[i], d[i + 1] + 1f)
        if (y < h - 1) {
          d[i] = minOf(d[i], d[i + w] + 1f)
          if (x < w - 1) d[i] = minOf(d[i], d[i + w + 1] + diagonal)
          if (x > 0) d[i] = minOf(d[i], d[i + w - 1] + diagonal)
        }
      }
    }

    // A chamfer distance is octagonal; one 3x3 average rounds its corners off the drawn lines.
    val soft = FloatArray(w * h)
    for (y in 0 until h) {
      for (x in 0 until w) {
        var sum = 0f
        for (dy in -1..1) for (dx in -1..1) sum += d[fields.index(x + dx, y + dy)]
        soft[y * w + x] = sum / 9f
      }
    }
    return soft
  }

  /**
   * Stroked a segment at a time, because a river widens downstream and a stroke has one width. Ends where the
   * course first reaches the sea: the coastline is the river's mouth, whatever the data says beyond it.
   */
  private fun river(g: Graphics2D, view: Viewport, river: TrailScene.River, fields: TrailFields) {
    val course = river.course
    for (k in 0 until course.size - 1) {
      val from = course[k]
      var to = course[k + 1]
      val reachesSea = isSea(view, fields, to)
      if (isSea(view, fields, from)) break
      if (reachesSea) to = shoreBetween(view, fields, from, to)

      val pixels = widthPixels(view, river, k)
      g.stroke = BasicStroke(pixels.toFloat(), if (reachesSea) BasicStroke.CAP_BUTT else BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND)
      g.draw(Line2D.Double(view.screenX(from.x), view.screenY(from.y), view.screenX(to.x), view.screenY(to.y)))
      if (reachesSea) break
    }
  }

  /** How wide segment [k] of a river is drawn: it widens from source to mouth. */
  fun widthPixels(view: Viewport, river: TrailScene.River, k: Int): Double {
    val along = k.toDouble() / (river.course.size - 1)
    val metres = river.sourceWidthMetres + (river.mouthWidthMetres - river.sourceWidthMetres) * along
    return (metres / view.metresPerPixel).coerceAtLeast(MIN_RIVER_PIXELS)
  }

  fun isSea(view: Viewport, fields: TrailFields, p: Vec2d): Boolean {
    return fields.isSea(fields.index(view.screenX(p.x).roundToInt(), view.screenY(p.y).roundToInt()))
  }

  /** Where a segment from land to sea crosses the shore, to a tenth of a pixel. */
  private fun shoreBetween(view: Viewport, fields: TrailFields, land: Vec2d, sea: Vec2d): Vec2d {
    var a = land
    var b = sea
    repeat(12) {
      val mid = Vec2d((a.x + b.x) / 2, (a.y + b.y) / 2)
      if (isSea(view, fields, mid)) b = mid else a = mid
    }
    return a
  }
}
