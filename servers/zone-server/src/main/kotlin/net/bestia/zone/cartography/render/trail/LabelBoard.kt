package net.bestia.zone.cartography.render.trail

import java.awt.BasicStroke
import java.awt.Color
import java.awt.Font
import java.awt.Graphics2D
import java.awt.font.TextLayout
import java.awt.geom.AffineTransform
import java.awt.geom.Rectangle2D
import kotlin.math.PI

/**
 * Text on the map, first come first placed: a label that would overlap one already set is dropped.
 *
 * Callers place in order of importance, so a town name wins over a spring and every name wins over a
 * contour height. Each label gets a pale halo, which is what keeps it legible over contours and forest.
 */
internal class LabelBoard(private val width: Int, private val height: Int) {

  private val taken = ArrayList<Rectangle2D>()

  /** Holds space for a symbol, so no label is set on top of it. */
  fun reserve(box: Rectangle2D) {
    taken.add(box)
  }

  /**
   * Sets [text] at the first of [offsets] that is free. Each offset places the text's centre relative to
   * the anchor; returns whether any was free.
   */
  fun place(
    g: Graphics2D,
    text: String,
    font: Font,
    colour: Color,
    anchorX: Double,
    anchorY: Double,
    offsets: List<Pair<Double, Double>>,
  ): Boolean {
    val layout = TextLayout(text, font, g.fontRenderContext)
    val bounds = layout.bounds

    for ((dx, dy) in offsets) {
      val left = anchorX + dx - bounds.width / 2.0
      val baseline = anchorY + dy + bounds.height / 2.0
      val box = Rectangle2D.Double(left - PADDING, baseline - bounds.height - PADDING, bounds.width + 2 * PADDING, bounds.height + 2 * PADDING)
      if (collides(box)) continue

      taken.add(box)
      paint(g, layout, AffineTransform.getTranslateInstance(left - bounds.x, baseline - (bounds.height + bounds.y)), colour)
      return true
    }
    return false
  }

  /** Sets [text] centred on a point and turned to [angle], kept upright. */
  fun placeRotated(g: Graphics2D, text: String, font: Font, colour: Color, x: Double, y: Double, angle: Double): Boolean {
    val layout = TextLayout(text, font, g.fontRenderContext)
    val bounds = layout.bounds
    val upright = when {
      angle > PI / 2 -> angle - PI
      angle < -PI / 2 -> angle + PI
      else -> angle
    }

    val transform = AffineTransform.getTranslateInstance(x, y)
    transform.rotate(upright)
    transform.translate(-bounds.width / 2.0 - bounds.x, bounds.height / 2.0 - (bounds.height + bounds.y))

    val box = transform.createTransformedShape(bounds).bounds2D
    if (collides(box)) return false

    taken.add(box)
    paint(g, layout, transform, colour)
    return true
  }

  /** Off the page counts as taken: a name cut by the edge reads as a different name. */
  private fun collides(box: Rectangle2D): Boolean {
    val onPage = box.minX >= 0 && box.minY >= 0 && box.maxX <= width && box.maxY <= height
    return !onPage || taken.any { it.intersects(box) }
  }

  private fun paint(g: Graphics2D, layout: TextLayout, at: AffineTransform, colour: Color) {
    val outline = layout.getOutline(at)
    g.color = TrailPalette.halo
    g.stroke = BasicStroke(HALO_WIDTH, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND)
    g.draw(outline)
    g.color = colour
    g.fill(outline)
  }

  private companion object {
    const val PADDING = 2.0
    const val HALO_WIDTH = 2.8f
  }
}
