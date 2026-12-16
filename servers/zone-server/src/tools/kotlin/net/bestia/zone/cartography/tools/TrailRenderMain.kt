package net.bestia.zone.cartography.tools

import net.bestia.worldgen.core.FloatLayer
import net.bestia.worldgen.core.LayerId
import net.bestia.worldgen.pipeline.GeneratedWorld
import net.bestia.worldgen.pipeline.StandardWorld
import net.bestia.worldgen.render.Viewport
import net.bestia.worldgen.vector.Aabb
import net.bestia.worldgen.vector.FeatureKind
import net.bestia.worldgen.vector.PointMarker
import net.bestia.worldgen.vector.Vec2d
import net.bestia.zone.cartography.render.PlaceNames
import net.bestia.zone.cartography.render.trail.TrailLegend
import net.bestia.zone.cartography.render.trail.TrailSceneSource
import net.bestia.zone.cartography.render.trail.TrailStyle
import java.awt.Color
import java.awt.image.BufferedImage
import java.util.Locale
import javax.imageio.ImageIO

/**
 * Renders one window of a generated world in the hiking map style, with its legend beside it.
 *
 * ```
 * ./gradlew :zone-server:trailRender -Pgenesis
 * ./gradlew :zone-server:trailRender -Pgenesis -Px=64000 -Py=64000 -Pmpp=20 -Psize=1000
 * ```
 *
 * Without `-Px`/`-Py` it picks the window itself: the settlement with the most streets, then the most relief
 * within the window, and more if some of it is sea. That is the spike's question - does the style hold up on real country -
 * and a flat inland window answers it least.
 */
object TrailRenderMain {

  private const val X = "--x"
  private const val Y = "--y"
  private const val MPP = "--mpp"
  private const val SIZE = "--size"
  private const val OUT = "--out"

  private const val LEGEND_COLUMN = 224

  /** Relief in metres one street is worth when choosing the window: the town must be a real one first. */
  private const val STREET_SCORE = 150.0

  @JvmStatic
  fun main(argv: Array<String>) {
    val args = MapToolArgs.parse(argv, setOf(X, Y, MPP, SIZE, OUT))
    val size = args.int(SIZE, 1000)
    val metresPerPixel = args.double(MPP, 20.0)

    val startedAt = System.nanoTime()
    val generated = StandardWorld.build(args.config, params = args.params)
    val generatedAt = System.nanoTime()

    val center = if (args.string(X) != null && args.string(Y) != null) {
      Vec2d(args.double(X, 0.0), args.double(Y, 0.0))
    } else {
      mostVariedTown(generated, size * metresPerPixel)
    }
    val view = Viewport(center.x, center.y, metresPerPixel, size, size)

    val scene = TrailSceneSource.of(generated, view)
    val sceneAt = System.nanoTime()
    val map = TrailStyle().render(view, scene)
    val renderedAt = System.nanoTime()

    val sheet = BufferedImage(size + LEGEND_COLUMN, size, BufferedImage.TYPE_INT_RGB)
    val g = sheet.createGraphics()
    try {
      g.color = Color.WHITE
      g.fillRect(0, 0, sheet.width, sheet.height)
      g.drawImage(map, 0, 0, null)
      TrailLegend.draw(g, sheet.width - 12.0, 12.0)
    } finally {
      g.dispose()
    }

    val out = args.file(OUT, "build/trail-map/world.png")
    out.parentFile?.mkdirs()
    ImageIO.write(sheet, "png", out)

    println(
      "seed %d, centre %.0f,%.0f, %.0f m/px, %.0f km across: %d settlements, %d rivers, %d ways, %d marks".format(
        Locale.ROOT, args.config.seed, center.x, center.y, metresPerPixel, size * metresPerPixel / 1000.0,
        scene.settlements.size, scene.rivers.size, scene.ways.size, scene.pois.size
      )
    )
    println(
      "generate %d ms, scene %d ms, render %d ms -> %s".format(
        Locale.ROOT, (generatedAt - startedAt) / 1_000_000, (sceneAt - generatedAt) / 1_000_000,
        (renderedAt - sceneAt) / 1_000_000, out.absolutePath
      )
    )
  }

  /**
   * The founded settlement with the most streets and relief around it, with a bonus for some sea in view.
   *
   * Scored on the kilometre elevation raster, which is plenty to rank windows tens of kilometres wide.
   */
  private fun mostVariedTown(generated: GeneratedWorld, extentMetres: Double): Vec2d {
    val elevation = generated.world.layers.require<FloatLayer>(LayerId.ELEVATION)
    val chronicle = generated.world.chronicle
    val seaLevel = generated.config.seaLevel
    val half = extentMetres / 2.0

    val towns = generated.world.features.query(generated.config.worldBounds)
      .filterIsInstance<PointMarker>()
      .filter { it.kind == FeatureKind.SETTLEMENT && PlaceNames.wasFounded(chronicle, it) }

    val best = towns.maxByOrNull { town ->
      val streets = generated.world.features.query(Aabb(town.position.x - 1500, town.position.y - 1500, town.position.x + 1500, town.position.y + 1500))
        .count { it.kind == FeatureKind.STREET }
      var lowest = Double.MAX_VALUE
      var highest = -Double.MAX_VALUE
      var sea = 0
      var samples = 0
      var dy = -half
      while (dy <= half) {
        var dx = -half
        while (dx <= half) {
          val e = elevation.sampleBilinear(town.position.x + dx, town.position.y + dy)
          samples++
          if (e < seaLevel) sea++ else {
            lowest = minOf(lowest, e)
            highest = maxOf(highest, e)
          }
          dx += 1000.0
        }
        dy += 1000.0
      }
      val seaShare = sea.toDouble() / samples
      val coastBonus = if (seaShare in 0.08..0.45) 800.0 else 0.0
      streets * STREET_SCORE + (if (highest > lowest) highest - lowest else 0.0) + coastBonus
    } ?: error("This world has no founded settlement to centre a map on; pass -Px and -Py")

    println("picked ${PlaceNames.nameOf(chronicle, best) ?: "an unnamed town"} at ${best.position.x.toInt()},${best.position.y.toInt()}")
    return best.position
  }
}
