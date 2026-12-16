package net.bestia.zone.cartography.render.trail

import net.bestia.worldgen.render.Viewport
import net.bestia.worldgen.vector.Vec2d
import java.awt.geom.Path2D

/** World geometry onto the page. */
internal object Screen {

  fun path(view: Viewport, points: List<Vec2d>, closed: Boolean = false): Path2D.Double {
    val path = Path2D.Double()
    points.forEachIndexed { i, p ->
      val x = view.screenX(p.x)
      val y = view.screenY(p.y)
      if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
    }
    if (closed) path.closePath()
    return path
  }

  /** An isoline traced on the pixel grid. Grid and screen coordinates agree, as [Viewport.screenX] does. */
  fun path(line: Isolines.Line): Path2D.Double {
    val path = Path2D.Double()
    for (k in 0 until line.size) {
      val x = line.xs[k]
      val y = line.ys[k]
      if (k == 0) path.moveTo(x, y) else path.lineTo(x, y)
    }
    if (line.closed) path.closePath()
    return path
  }
}
