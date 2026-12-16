package net.bestia.zone.cartography.render.trail

import net.bestia.worldgen.render.Viewport
import net.bestia.zone.cartography.render.trail.TrailScene.WayKind
import java.awt.BasicStroke
import java.awt.Color
import java.awt.Graphics2D
import java.awt.Shape

/**
 * Roads and paths, lightest first so a road crossing a trail is drawn over it.
 *
 * - **Major road**: a coloured band between two dark lines, the `===` a reader takes as "paved".
 * - **Street**: the same band, narrower and white, so a town's streets read as one family with the road.
 * - **Minor road**: a single dark dashed line.
 * - **Trail**: a finer dashed line in red, the hiking-map colour for a marked path.
 *
 * A cased kind draws every casing before any fill, so where two roads of a kind meet the bands run together
 * instead of each one cutting the other's edge.
 */
internal object WayInk {

  private const val MAJOR_CASING = 6.0f
  private const val MAJOR_FILL = 3.4f
  private const val STREET_CASING = 3.2f
  private const val STREET_FILL = 1.8f
  private const val MINOR_WIDTH = 1.5f
  private const val TRAIL_WIDTH = 1.3f

  private val MINOR_DASH = floatArrayOf(6f, 3f)
  private val TRAIL_DASH = floatArrayOf(4f, 3f)

  fun draw(g: Graphics2D, view: Viewport, scene: TrailScene) {
    dashed(g, view, scene, WayKind.TRAIL, TrailPalette.trail, TRAIL_WIDTH, TRAIL_DASH)
    dashed(g, view, scene, WayKind.MINOR_ROAD, TrailPalette.minorRoad, MINOR_WIDTH, MINOR_DASH)
    cased(g, view, scene, WayKind.STREET, STREET_CASING, STREET_FILL, TrailPalette.streetFill)
    cased(g, view, scene, WayKind.MAJOR_ROAD, MAJOR_CASING, MAJOR_FILL, TrailPalette.majorRoadFill)
  }

  /** How wide a way of [kind] is inked, casing included. */
  fun outerWidth(kind: WayKind): Float {
    return when (kind) {
      WayKind.MAJOR_ROAD -> MAJOR_CASING
      WayKind.STREET -> STREET_CASING
      WayKind.MINOR_ROAD -> MINOR_WIDTH
      WayKind.TRAIL -> TRAIL_WIDTH
    }
  }

  /** A way of [kind] along [path] without its dashes: a bridge deck is built, so it is drawn unbroken. */
  fun deck(g: Graphics2D, kind: WayKind, path: Shape) {
    when (kind) {
      WayKind.TRAIL -> stroke(g, path, TrailPalette.trail, BasicStroke(TRAIL_WIDTH, BasicStroke.CAP_BUTT, BasicStroke.JOIN_ROUND))
      WayKind.MINOR_ROAD -> stroke(g, path, TrailPalette.minorRoad, BasicStroke(MINOR_WIDTH, BasicStroke.CAP_BUTT, BasicStroke.JOIN_ROUND))
      else -> sample(g, kind, path)
    }
  }

  /** One way of [kind] along [path], as the map draws it. For the legend. */
  fun sample(g: Graphics2D, kind: WayKind, path: Shape) {
    when (kind) {
      WayKind.TRAIL -> stroke(g, path, TrailPalette.trail, BasicStroke(TRAIL_WIDTH, BasicStroke.CAP_BUTT, BasicStroke.JOIN_ROUND, 10f, TRAIL_DASH, 0f))
      WayKind.MINOR_ROAD -> stroke(g, path, TrailPalette.minorRoad, BasicStroke(MINOR_WIDTH, BasicStroke.CAP_BUTT, BasicStroke.JOIN_ROUND, 10f, MINOR_DASH, 0f))
      WayKind.STREET -> {
        stroke(g, path, TrailPalette.roadCasing, BasicStroke(STREET_CASING, BasicStroke.CAP_BUTT, BasicStroke.JOIN_ROUND))
        stroke(g, path, TrailPalette.streetFill, BasicStroke(STREET_FILL, BasicStroke.CAP_BUTT, BasicStroke.JOIN_ROUND))
      }

      WayKind.MAJOR_ROAD -> {
        stroke(g, path, TrailPalette.roadCasing, BasicStroke(MAJOR_CASING, BasicStroke.CAP_BUTT, BasicStroke.JOIN_ROUND))
        stroke(g, path, TrailPalette.majorRoadFill, BasicStroke(MAJOR_FILL, BasicStroke.CAP_BUTT, BasicStroke.JOIN_ROUND))
      }
    }
  }

  private fun stroke(g: Graphics2D, path: Shape, colour: Color, stroke: BasicStroke) {
    g.color = colour
    g.stroke = stroke
    g.draw(path)
  }

  private fun dashed(g: Graphics2D, view: Viewport, scene: TrailScene, kind: WayKind, colour: Color, width: Float, dash: FloatArray) {
    g.color = colour
    g.stroke = BasicStroke(width, BasicStroke.CAP_BUTT, BasicStroke.JOIN_ROUND, 10f, dash, 0f)
    for (way in scene.ways.filter { it.kind == kind }) g.draw(Screen.path(view, way.points))
  }

  private fun cased(g: Graphics2D, view: Viewport, scene: TrailScene, kind: WayKind, casing: Float, fill: Float, fillColour: Color) {
    val paths = scene.ways.filter { it.kind == kind }.map { Screen.path(view, it.points) }

    g.color = TrailPalette.roadCasing
    g.stroke = BasicStroke(casing, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND)
    for (path in paths) g.draw(path)

    g.color = fillColour
    g.stroke = BasicStroke(fill, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND)
    for (path in paths) g.draw(path)
  }
}
