package net.bestia.zone.cartography.render.trail

import net.bestia.worldgen.core.GenRng
import java.awt.BasicStroke
import java.awt.Graphics2D
import java.awt.geom.Ellipse2D
import java.awt.geom.Line2D
import java.awt.geom.Path2D
import kotlin.math.ceil
import kotlin.math.floor

/**
 * What grows on the ground: a forest's border and its tree pictograms, and the marks of a swamp.
 *
 * Symbols stand on a lattice in **world** space, jittered by a hash of the lattice cell, so a tree stays on its
 * spot as the map pans. They keep [TREE_INSET_PIXELS] inside the border, which is what lets the border read as
 * a clean line instead of a ragged fringe of half-clipped trees.
 */
internal object CoverInk {

  private const val TREE_PITCH_METRES = 230.0
  private const val TREE_JITTER = 0.32
  private const val TREE_SIZE_PIXELS = 5.2
  private const val TREE_INSET_PIXELS = 4.0

  /** Above this, woods are conifer; below, a mix that leans broadleaf. */
  private const val CONIFER_FROM_METRES = 1100.0
  private const val LOWLAND_CONIFER_SHARE = 0.3

  private const val SWAMP_PITCH_X_METRES = 190.0
  private const val SWAMP_PITCH_Y_METRES = 120.0
  private const val SWAMP_MARK_PIXELS = 7.0

  private const val FOREST_EDGE_WIDTH = 0.9f
  private const val SWAMP_INK_WIDTH = 0.8f

  private const val TREE_SALT = 0x7ee5L
  private const val SWAMP_SALT = 0x5a3bL

  fun draw(g: Graphics2D, fields: TrailFields, keepClear: KeepClear) {
    g.color = TrailPalette.forestEdge
    g.stroke = BasicStroke(FOREST_EDGE_WIDTH, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND)
    for (line in Isolines.trace(fields.forest, fields.width, fields.height, 0.5)) g.draw(Screen.path(line))

    swampMarks(g, fields, keepClear)
    trees(g, fields, keepClear)
  }

  private fun trees(g: Graphics2D, fields: TrailFields, keepClear: KeepClear) {
    g.color = TrailPalette.treeInk
    g.stroke = BasicStroke(0.9f, BasicStroke.CAP_BUTT, BasicStroke.JOIN_MITER)

    lattice(fields, TREE_PITCH_METRES, TREE_PITCH_METRES, TREE_SALT) { sx, sy, hash ->
      val inside = insideByMargin(fields.forest, fields, sx, sy, TREE_INSET_PIXELS)
      val onSwamp = fields.sample(fields.swamp, sx, sy) >= 0.5f
      if (!inside || onSwamp || !keepClear.isClear(sx, sy)) return@lattice

      val elevation = fields.sample(fields.elevation, sx, sy)
      val conifer = elevation > CONIFER_FROM_METRES || unit(hash, 3) < LOWLAND_CONIFER_SHARE
      if (conifer) conifer(g, sx, sy) else broadleaf(g, sx, sy)
    }
  }

  private fun swampMarks(g: Graphics2D, fields: TrailFields, keepClear: KeepClear) {
    g.color = TrailPalette.swampInk
    g.stroke = BasicStroke(SWAMP_INK_WIDTH, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND)

    lattice(fields, SWAMP_PITCH_X_METRES, SWAMP_PITCH_Y_METRES, SWAMP_SALT) { sx, sy, _ ->
      if (!insideByMargin(fields.swamp, fields, sx, sy, SWAMP_MARK_PIXELS / 2 + 1.5) || !keepClear.isClear(sx, sy)) return@lattice

      swampMark(g, sx, sy)
    }
  }

  /** Three blades of grass on a water line: the mark a swamp has on every topographic map. */
  fun swampMark(g: Graphics2D, x: Double, y: Double) {
    g.color = TrailPalette.swampInk
    g.stroke = BasicStroke(SWAMP_INK_WIDTH, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND)
    val half = SWAMP_MARK_PIXELS / 2
    g.draw(Line2D.Double(x - half, y, x + half, y))
    g.draw(Line2D.Double(x - 1.6, y, x - 2.4, y - 2.2))
    g.draw(Line2D.Double(x, y, x, y - 2.8))
    g.draw(Line2D.Double(x + 1.6, y, x + 2.4, y - 2.2))
  }

  fun conifer(g: Graphics2D, x: Double, y: Double) {
    val s = TREE_SIZE_PIXELS
    val crown = Path2D.Double()
    crown.moveTo(x, y - s * 0.62)
    crown.lineTo(x + s * 0.36, y + s * 0.2)
    crown.lineTo(x - s * 0.36, y + s * 0.2)
    crown.closePath()
    g.fill(crown)
    g.draw(Line2D.Double(x, y + s * 0.2, x, y + s * 0.42))
  }

  fun broadleaf(g: Graphics2D, x: Double, y: Double) {
    val r = TREE_SIZE_PIXELS * 0.34
    g.fill(Ellipse2D.Double(x - r, y - TREE_SIZE_PIXELS * 0.55, 2 * r, 2 * r))
    g.draw(Line2D.Double(x, y - TREE_SIZE_PIXELS * 0.1, x, y + TREE_SIZE_PIXELS * 0.42))
  }

  private fun insideByMargin(field: FloatArray, fields: TrailFields, sx: Double, sy: Double, margin: Double): Boolean {
    return fields.sample(field, sx, sy) >= 0.5f &&
      fields.sample(field, sx - margin, sy) >= 0.5f &&
      fields.sample(field, sx + margin, sy) >= 0.5f &&
      fields.sample(field, sx, sy - margin) >= 0.5f &&
      fields.sample(field, sx, sy + margin) >= 0.5f
  }

  /** Visits a staggered, jittered lattice laid in world space, at screen positions inside the view. */
  private fun lattice(fields: TrailFields, pitchX: Double, pitchY: Double, salt: Long, visit: (Double, Double, Long) -> Unit) {
    val bounds = fields.view.bounds
    val rows = floor(bounds.minY / pitchY).toLong()..ceil(bounds.maxY / pitchY).toLong()
    for (row in rows) {
      val stagger = if (row % 2L == 0L) 0.0 else 0.5
      val columns = floor(bounds.minX / pitchX - stagger).toLong()..ceil(bounds.maxX / pitchX).toLong()
      for (column in columns) {
        val hash = GenRng.mix64(salt * 0x9E3779B97F4A7C15uL.toLong() + row * 0x632BE59BD9B4E019L + column)
        val wx = (column + stagger + (unit(hash, 0) - 0.5) * 2 * TREE_JITTER) * pitchX
        val wy = (row + (unit(hash, 1) - 0.5) * 2 * TREE_JITTER) * pitchY
        val sx = fields.view.screenX(wx)
        val sy = fields.view.screenY(wy)
        if (sx >= 0 && sy >= 0 && sx < fields.width && sy < fields.height) visit(sx, sy, hash)
      }
    }
  }

  /** One of several independent uniform draws packed into a hash, in 0..1. */
  private fun unit(hash: Long, which: Int): Double {
    return ((hash ushr (which * 16)) and 0xFFFF).toDouble() / 0xFFFF
  }
}
