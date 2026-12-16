package net.bestia.zone.cartography.render.trail

import java.awt.BasicStroke
import java.awt.Color
import java.awt.Font
import java.awt.Graphics2D
import java.awt.geom.Path2D
import kotlin.math.atan2
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Contour lines, their heights, and the edge of the snow.
 *
 * Every fifth line is an index contour: thicker, and the only one that carries a height. Where the slope is so
 * steep that minor lines would fall closer than [MIN_MINOR_SPACING_PIXELS] they are left out, so a cliff reads as
 * a bundle of index lines rather than a solid brown smear.
 */
internal object ReliefInk {

  const val INTERVAL_METRES = 50.0
  const val INDEX_EVERY = 5

  private const val MIN_MINOR_SPACING_PIXELS = 2.4
  private const val MIN_INDEX_SPACING_PIXELS = 1.1
  private const val MINOR_WIDTH = 0.55f
  private const val INDEX_WIDTH = 1.0f
  private const val MINOR_ALPHA = 0.55
  private const val INDEX_ALPHA = 0.85
  private const val SNOW_EDGE_WIDTH = 0.9f

  private const val HEIGHT_LABEL_MIN_LENGTH_PIXELS = 220.0
  private const val HEIGHT_LABEL_POINTS = 9f
  private const val HEIGHT_LABEL_HALF_LENGTH_PIXELS = 11.0

  class HeightLabel(val x: Double, val y: Double, val angle: Double, val text: String)

  /** Draws the lines and returns where their heights could go, for once the names have taken their places. */
  fun draw(g: Graphics2D, fields: TrailFields): List<HeightLabel> {
    val labels = ArrayList<HeightLabel>()
    val (lowest, highest) = range(fields.elevation)

    val firstStep = ceil(maxOf(lowest.toDouble(), fields.seaLevel + 1.0) / INTERVAL_METRES).toInt()
    val lastStep = floor(highest / INTERVAL_METRES).toInt()

    for (step in firstStep..lastStep) {
      val level = step * INTERVAL_METRES
      val isIndex = step % INDEX_EVERY == 0
      for (line in Isolines.trace(fields.elevation, fields.width, fields.height, level)) {
        stroke(g, fields, line, isIndex)
        if (isIndex) heightLabel(fields, line, level)?.let { labels.add(it) }
      }
    }

    g.color = TrailPalette.contourOnSnow
    g.stroke = BasicStroke(SNOW_EDGE_WIDTH, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND)
    for (line in Isolines.trace(fields.snow, fields.width, fields.height, 0.5)) g.draw(Screen.path(line))

    return labels
  }

  /** Sets the heights that fit, never across a way: a number on a trail hides which way the trail goes. */
  fun drawHeights(g: Graphics2D, heights: List<HeightLabel>, board: LabelBoard, keepClear: KeepClear) {
    val font = Font(Font.SANS_SERIF, Font.PLAIN, 1).deriveFont(HEIGHT_LABEL_POINTS)
    for (label in heights) {
      val reach = HEIGHT_LABEL_HALF_LENGTH_PIXELS
      val ends = listOf(-reach, 0.0, reach).map { label.x + cos(label.angle) * it to label.y + sin(label.angle) * it }
      if (ends.any { (x, y) -> keepClear.isNearWay(x, y) }) continue
      board.placeRotated(g, label.text, font, TrailPalette.contour, label.x, label.y, label.angle)
    }
  }

  /**
   * Splits a line into runs that look the same - hidden where too dense, blue on snow, brown elsewhere - and
   * strokes each run as one path, so translucent ink does not darken at every vertex.
   */
  private fun stroke(g: Graphics2D, fields: TrailFields, line: Isolines.Line, isIndex: Boolean) {
    val minSpacing = if (isIndex) MIN_INDEX_SPACING_PIXELS else MIN_MINOR_SPACING_PIXELS
    g.stroke = BasicStroke(if (isIndex) INDEX_WIDTH else MINOR_WIDTH, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND)

    var run: Path2D.Double? = null
    var runLook = Look.HIDDEN

    fun flush() {
      val current = run
      if (current != null && runLook != Look.HIDDEN) {
        val base = if (runLook == Look.SNOW) TrailPalette.contourOnSnow else TrailPalette.contour
        g.color = withAlpha(base, if (isIndex) INDEX_ALPHA else MINOR_ALPHA)
        g.draw(current)
      }
      run = null
    }

    for (k in 0 until line.size) {
      val i = fields.index(line.xs[k].roundToInt(), line.ys[k].roundToInt())
      val spacing = INTERVAL_METRES / fields.gradientMetresPerPixel(i).coerceAtLeast(1e-6)
      val look = when {
        spacing < minSpacing -> Look.HIDDEN
        fields.isSnow(i) -> Look.SNOW
        else -> Look.EARTH
      }

      if (look != runLook || run == null) {
        val previous = run?.currentPoint
        flush()
        runLook = look
        run = Path2D.Double().apply {
          // Start where the last run ended, so a change of look leaves no gap in the line.
          if (previous != null) moveTo(previous.x, previous.y) else moveTo(line.xs[k], line.ys[k])
        }
      }
      run!!.lineTo(line.xs[k], line.ys[k])
    }
    if (line.closed && line.size > 0) run?.lineTo(line.xs[0], line.ys[0])
    flush()
  }

  private fun heightLabel(fields: TrailFields, line: Isolines.Line, level: Double): HeightLabel? {
    if (line.size < 20 || length(line) < HEIGHT_LABEL_MIN_LENGTH_PIXELS) return null

    val mid = line.size / 2
    val i = fields.index(line.xs[mid].roundToInt(), line.ys[mid].roundToInt())
    if (fields.isSnow(i) || INTERVAL_METRES / fields.gradientMetresPerPixel(i).coerceAtLeast(1e-6) < MIN_MINOR_SPACING_PIXELS) return null

    val a = (mid - 5).coerceAtLeast(0)
    val b = (mid + 5).coerceAtMost(line.size - 1)
    val angle = atan2(line.ys[b] - line.ys[a], line.xs[b] - line.xs[a])
    return HeightLabel(line.xs[mid], line.ys[mid], angle, level.roundToInt().toString())
  }

  private fun length(line: Isolines.Line): Double {
    var sum = 0.0
    for (k in 1 until line.size) sum += hypot(line.xs[k] - line.xs[k - 1], line.ys[k] - line.ys[k - 1])
    return sum
  }

  private fun range(values: FloatArray): Pair<Float, Float> {
    var lowest = Float.MAX_VALUE
    var highest = -Float.MAX_VALUE
    for (v in values) {
      if (v < lowest) lowest = v
      if (v > highest) highest = v
    }
    return lowest to highest
  }

  private fun withAlpha(c: Color, alpha: Double): Color {
    return Color(c.red, c.green, c.blue, (alpha * 255).roundToInt())
  }

  private enum class Look { HIDDEN, EARTH, SNOW }
}
