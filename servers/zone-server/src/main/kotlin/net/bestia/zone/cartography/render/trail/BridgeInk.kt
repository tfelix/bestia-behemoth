package net.bestia.zone.cartography.render.trail

import net.bestia.worldgen.render.Viewport
import net.bestia.worldgen.vector.Vec2d
import net.bestia.zone.cartography.render.trail.TrailScene.WayKind
import java.awt.BasicStroke
import java.awt.Graphics2D
import java.awt.geom.Line2D
import java.awt.geom.Path2D
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.min
import kotlin.math.sin

/**
 * A bridge wherever a way crosses a river on land: the way drawn unbroken across the water, between two
 * parapet lines whose ends flare outward - the `)(` turned on its side that topographic maps use.
 *
 * Without it a dashed track looks like it fords the river wherever a gap in its dashes happens to fall.
 */
internal object BridgeInk {

  /** How far a deck reaches onto each bank, and how far the parapets stand off the way's own edge. */
  private const val BANK_PIXELS = 2.5
  private const val PARAPET_GAP_PIXELS = 1.3
  private const val PARAPET_WIDTH = 0.9f
  private const val FLARE_PIXELS = 2.2

  /**
   * One way crossing one river again within this distance gets no second bridge: a path zigzagging over a
   * stream would otherwise stack bridges into a smear. It also folds the double hit at a shared vertex.
   */
  private const val ONE_BRIDGE_PIXELS = 12.0

  /** Different ways crossing this close share one bridge, drawn for the heaviest of them. */
  private const val SHARED_BRIDGE_PIXELS = 7.0

  /** Below this angle a way runs along the bank rather than over the water, and gets no bridge. */
  private const val MIN_CROSSING_DEGREES = 20.0

  /**
   * A track or footpath fords a brook narrower than this. Its bridge would be shorter than its own flared
   * parapets and read as a star, and hiking maps leave such crossings unmarked too.
   */
  private const val FORD_PIXELS = 2.5

  class Crossing(val x: Double, val y: Double, val heading: Double, val riverPixels: Double, val kind: WayKind)

  fun draw(g: Graphics2D, view: Viewport, scene: TrailScene, fields: TrailFields) {
    for (crossing in crossings(view, scene, fields)) bridge(g, crossing)
  }

  fun crossings(view: Viewport, scene: TrailScene, fields: TrailFields): List<Crossing> {
    val found = ArrayList<Crossing>()
    // Heaviest first, so a footpath meeting a road at the river shares the road's bridge rather than the reverse.
    for (way in scene.ways.filter { it.kind != WayKind.STREET }.sortedByDescending { it.kind.weight() }) {
      val path = way.points.map { screen(view, it) }
      for (river in scene.rivers) {
        val course = river.course.map { screen(view, it) }
        val bridged = ArrayList<Crossing>()
        for (k in 0 until course.size - 1) {
          for (j in 0 until path.size - 1) {
            val hit = intersection(path[j], path[j + 1], course[k], course[k + 1]) ?: continue
            if (WaterwayInk.isSea(view, fields, world(view, hit))) continue
            if (bridged.any { hypot(it.x - hit.x, it.y - hit.y) < ONE_BRIDGE_PIXELS }) continue
            if (found.any { hypot(it.x - hit.x, it.y - hit.y) < SHARED_BRIDGE_PIXELS }) continue

            val heading = Math.atan2(path[j + 1].y - path[j].y, path[j + 1].x - path[j].x)
            val flow = Math.atan2(course[k + 1].y - course[k].y, course[k + 1].x - course[k].x)
            if (crossingDegrees(heading, flow) < MIN_CROSSING_DEGREES) continue

            val riverPixels = WaterwayInk.widthPixels(view, river, k)
            if (riverPixels < FORD_PIXELS && way.kind.weight() <= WayKind.MINOR_ROAD.weight()) continue

            bridged.add(Crossing(hit.x, hit.y, heading, riverPixels, way.kind))
          }
        }
        found.addAll(bridged)
      }
    }
    return found
  }

  private fun WayKind.weight(): Int {
    return when (this) {
      WayKind.MAJOR_ROAD -> 3
      WayKind.STREET -> 2
      WayKind.MINOR_ROAD -> 1
      WayKind.TRAIL -> 0
    }
  }

  /** The angle between two lines, ignoring which way either runs: 0 parallel, 90 square. */
  private fun crossingDegrees(a: Double, b: Double): Double {
    val degrees = Math.toDegrees(abs(a - b)) % 180.0
    return min(degrees, 180.0 - degrees)
  }

  private fun bridge(g: Graphics2D, c: Crossing) {
    val half = c.riverPixels / 2 + BANK_PIXELS
    val dx = cos(c.heading)
    val dy = sin(c.heading)
    // The normal, pointing to the way's left.
    val nx = -dy
    val ny = dx

    WayInk.deck(g, c.kind, Line2D.Double(c.x - dx * half, c.y - dy * half, c.x + dx * half, c.y + dy * half))

    g.color = TrailPalette.ink
    g.stroke = BasicStroke(PARAPET_WIDTH, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND)
    val offset = WayInk.outerWidth(c.kind) / 2 + PARAPET_GAP_PIXELS
    for (side in doubleArrayOf(-1.0, 1.0)) {
      val ox = nx * offset * side
      val oy = ny * offset * side
      val parapet = Path2D.Double()
      // Flared ends: each parapet bends away from the way as it reaches the bank.
      parapet.moveTo(c.x - dx * (half + FLARE_PIXELS) + ox + nx * FLARE_PIXELS * side, c.y - dy * (half + FLARE_PIXELS) + oy + ny * FLARE_PIXELS * side)
      parapet.lineTo(c.x - dx * half + ox, c.y - dy * half + oy)
      parapet.lineTo(c.x + dx * half + ox, c.y + dy * half + oy)
      parapet.lineTo(c.x + dx * (half + FLARE_PIXELS) + ox + nx * FLARE_PIXELS * side, c.y + dy * (half + FLARE_PIXELS) + oy + ny * FLARE_PIXELS * side)
      g.draw(parapet)
    }
  }

  private fun intersection(a: Vec2d, b: Vec2d, c: Vec2d, d: Vec2d): Vec2d? {
    val rx = b.x - a.x
    val ry = b.y - a.y
    val sx = d.x - c.x
    val sy = d.y - c.y
    val denominator = rx * sy - ry * sx
    if (denominator == 0.0) return null

    val t = ((c.x - a.x) * sy - (c.y - a.y) * sx) / denominator
    val u = ((c.x - a.x) * ry - (c.y - a.y) * rx) / denominator
    if (t < 0.0 || t > 1.0 || u < 0.0 || u > 1.0) return null
    return Vec2d(a.x + rx * t, a.y + ry * t)
  }

  private fun screen(view: Viewport, p: Vec2d): Vec2d {
    return Vec2d(view.screenX(p.x), view.screenY(p.y))
  }

  private fun world(view: Viewport, p: Vec2d): Vec2d {
    return Vec2d(view.minX + (p.x + 0.5) * view.metresPerPixel, view.minY + (view.heightPx - p.y - 0.5) * view.metresPerPixel)
  }
}
