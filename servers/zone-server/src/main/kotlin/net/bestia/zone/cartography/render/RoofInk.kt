package net.bestia.zone.cartography.render

import net.bestia.worldgen.civ.BuildingChannels
import net.bestia.worldgen.civ.BuildingFunction
import net.bestia.worldgen.civ.PlacedWing
import net.bestia.worldgen.civ.RoofMaterial
import net.bestia.worldgen.civ.RoofShape
import net.bestia.worldgen.vector.Vec2d
import net.bestia.worldgen.render.Colors
import net.bestia.worldgen.render.Viewport
import net.bestia.worldgen.vector.FootprintFeature
import java.awt.BasicStroke
import java.awt.Graphics2D
import java.awt.geom.AffineTransform
import java.awt.geom.Area
import java.awt.geom.Path2D
import kotlin.math.abs
import kotlin.math.max

/**
 * Roofs as a hand-drawn town plan shows them: each slope one flat tone, lit from the north-west, with a soft
 * shadow to the south-east.
 *
 * The slopes come from the roof shape the town generator chose, so a gable splits along its ridge and a hipped
 * roof shows its four faces. Flat tones rather than shading keep the plan stylized; the light alone tells
 * which way a slope faces.
 */
object RoofInk {

  /** Draws all shadows first, so no shadow falls on a neighbour's roof. */
  fun draw(g: Graphics2D, view: Viewport, buildings: List<FootprintFeature>) {
    shadows(g, view, buildings)
    for (building in buildings) {
      roof(g, view, building)
    }
  }

  private fun shadows(g: Graphics2D, view: Viewport, buildings: List<FootprintFeature>) {
    val shadow = Area()
    for (building in buildings) {
      if (widthPixels(view, building) < MIN_SHADOW_PIXELS) continue

      val metres = SHADOW_BASE_METRES + SHADOW_METRES_PER_STOREY * storeysOf(building)
      val offset = metres / view.metresPerPixel
      for (wing in PlacedWing.of(building)) {
        val footprint = polygon(view, wing.corners())
        shadow.add(Area(AffineTransform.getTranslateInstance(offset, offset).createTransformedShape(footprint)))
      }
    }
    g.color = WaterInk.rgba(SHADOW, SHADOW_ALPHA)
    g.fill(shadow)
  }

  private fun roof(g: Graphics2D, view: Viewport, building: FootprintFeature) {
    val tones = tonesOf(building)
    // An L-shaped house is its wings, each roofed on its own. The outline is drawn round all of them at once,
    // so no edge is inked where two wings meet.
    val wings = PlacedWing.of(building)
    val outline = Area()
    for (wing in wings) {
      outline.add(Area(polygon(view, wing.corners())))
    }

    if (widthPixels(view, building) < MIN_SLOPE_PIXELS) {
      g.color = WaterInk.rgba(Colors.mix(tones.shade, tones.lit, 0.5), 1.0)
      g.fill(outline)
      return
    }

    val slopes = wings.flatMap { slopesOf(it, shapeOf(building)) }
    for (slope in slopes) {
      val facing = (slope.normal.x * LIGHT.x + slope.normal.y * LIGHT.y + 1.0) / 2.0
      g.color = WaterInk.rgba(Colors.mix(tones.shade, tones.lit, facing), 1.0)
      g.fill(polygon(view, slope.corners))
    }

    g.color = WaterInk.rgba(EDGE, RIDGE_ALPHA)
    g.stroke = BasicStroke(RIDGE_PIXELS, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND)
    for (slope in slopes) {
      g.draw(polygon(view, slope.corners))
    }

    g.color = WaterInk.rgba(EDGE, EDGE_ALPHA)
    g.stroke = BasicStroke(EDGE_PIXELS, BasicStroke.CAP_BUTT, BasicStroke.JOIN_MITER)
    g.draw(outline)
  }

  /**
   * The roof's faces, each with its outward direction in world space.
   *
   * A flat roof is one face pointing straight up, which [LIGHT] meets at half strength.
   */
  private fun slopesOf(wing: PlacedWing, shape: RoofShape): List<Slope> {
    val c = wing.centre
    val along = wing.bearing
    val across = Vec2d(-along.y, along.x)
    val length = along * wing.halfLength
    val width = across * wing.halfWidth

    return when (shape) {
      RoofShape.FLAT -> listOf(Slope(wing.corners(), Vec2d(0.0, 0.0)))

      RoofShape.GABLE -> listOf(
        Slope(listOf(c - length, c + length, c + length + width, c - length + width), across),
        Slope(listOf(c - length, c + length, c + length - width, c - length - width), across * -1.0)
      )

      RoofShape.HIP -> {
        val ridge = along * max(wing.halfLength - wing.halfWidth, 0.0)
        listOf(
          Slope(listOf(c - ridge, c + ridge, c + length + width, c - length + width), across),
          Slope(listOf(c - ridge, c + ridge, c + length - width, c - length - width), across * -1.0),
          Slope(listOf(c + ridge, c + length - width, c + length + width), along),
          Slope(listOf(c - ridge, c - length - width, c - length + width), along * -1.0)
        )
      }
    }
  }

  /**
   * Stone grey for the buildings a town is governed, defended and worshipped from, as the reference plans show
   * them; clay or straw for everything else, by what the roof is made of.
   */
  private fun tonesOf(building: FootprintFeature): Tones {
    val function = BuildingFunction.entries.getOrNull(attributeOf(building, BuildingChannels.FUNCTION).toInt())
    val material = RoofMaterial.entries.getOrNull(attributeOf(building, BuildingChannels.ROOF_MATERIAL).toInt())
    val base = when {
      function in STONE_ROOFED -> SLATE
      material == RoofMaterial.TILE -> CLAY
      else -> STRAW
    }

    // No two neighbours quite alike, as in a hand-coloured plan, but never far enough apart to read as a code.
    val jitter = ((building.id.hashCode() ushr 3) % JITTER_STEPS) / (JITTER_STEPS - 1.0) * 2.0 - 1.0
    val toward = if (jitter > 0) WHITE else BLACK
    return Tones(
      lit = Colors.mix(base.lit, toward, abs(jitter) * JITTER_SHARE),
      shade = Colors.mix(base.shade, toward, abs(jitter) * JITTER_SHARE)
    )
  }

  private fun shapeOf(building: FootprintFeature): RoofShape {
    return RoofShape.entries.getOrNull(attributeOf(building, BuildingChannels.ROOF_SHAPE).toInt()) ?: RoofShape.GABLE
  }

  private fun storeysOf(building: FootprintFeature): Double {
    return attributeOf(building, BuildingChannels.STOREYS).coerceIn(1.0, MAX_SHADOW_STOREYS)
  }

  /** -1 where a building carries no such channel, which every lookup above treats as "unknown". */
  private fun attributeOf(building: FootprintFeature, name: String): Double {
    val table = building.attributes ?: return -1.0
    if (name !in table.channelNames) return -1.0
    return building.attribute(name)
  }

  private fun widthPixels(view: Viewport, building: FootprintFeature): Double {
    return building.halfWidth * 2.0 / view.metresPerPixel
  }

  private fun polygon(view: Viewport, corners: List<Vec2d>): Path2D.Double {
    val path = Path2D.Double()
    for ((i, v) in corners.withIndex()) {
      val x = view.screenX(v.x)
      val y = view.screenY(v.y)
      if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
    }
    path.closePath()
    return path
  }

  private class Slope(val corners: List<Vec2d>, val normal: Vec2d)

  private class Tones(val lit: Int, val shade: Int)

  /** Light from the north-west, the cartographer's convention, in world space where y runs north. */
  private val LIGHT = Vec2d(-1.0, 1.0).normalized()

  private val STONE_ROOFED = setOf(BuildingFunction.TEMPLE, BuildingFunction.CIVIC, BuildingFunction.FORTIFICATION)

  private val CLAY = Tones(lit = Colors.rgb(222, 132, 78), shade = Colors.rgb(158, 74, 42))
  private val STRAW = Tones(lit = Colors.rgb(226, 184, 104), shade = Colors.rgb(170, 122, 58))
  private val SLATE = Tones(lit = Colors.rgb(176, 178, 176), shade = Colors.rgb(112, 116, 120))

  private val WHITE = Colors.rgb(255, 255, 255)
  private val BLACK = Colors.rgb(0, 0, 0)
  private const val JITTER_STEPS = 9
  private const val JITTER_SHARE = 0.12

  private val EDGE = Colors.rgb(66, 44, 30)
  private const val EDGE_PIXELS = 0.9f
  private const val EDGE_ALPHA = 0.85
  private const val RIDGE_PIXELS = 0.6f
  private const val RIDGE_ALPHA = 0.45

  private val SHADOW = Colors.rgb(52, 40, 30)
  private const val SHADOW_ALPHA = 0.3
  private const val SHADOW_BASE_METRES = 0.6
  private const val SHADOW_METRES_PER_STOREY = 0.7
  private const val MAX_SHADOW_STOREYS = 4.0

  /** Below this a roof is a dot: two slopes and an outline would be one muddy pixel. */
  private const val MIN_SLOPE_PIXELS = 4.0
  private const val MIN_SHADOW_PIXELS = 3.0
}
