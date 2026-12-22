package net.bestia.zone.cartography.render

import net.bestia.worldgen.vector.PointMarker
import net.bestia.worldgen.render.optionalAttribute
import net.bestia.worldgen.civ.BridgeChannels
import java.awt.geom.Line2D
import net.bestia.worldgen.civ.DistrictChannels
import net.bestia.worldgen.civ.DistrictKind
import net.bestia.worldgen.civ.RoadClass
import net.bestia.worldgen.render.Viewport
import net.bestia.worldgen.vector.AreaFeature
import net.bestia.worldgen.vector.FeatureKind
import net.bestia.worldgen.vector.FootprintFeature
import net.bestia.worldgen.vector.PolylineFeature
import net.bestia.worldgen.vector.Profiles
import net.bestia.worldgen.vector.VectorFeature
import java.awt.BasicStroke
import java.awt.Graphics2D
import java.awt.image.BufferedImage
import java.awt.geom.Path2D

/**
 * A settlement from above: quarters, streets, roofs, walls. The minimap's style.
 *
 * Where [AtlasStyle] is symbolic - a mountain is a drawn mountain - this is literal. Every building is its own
 * footprint at its own bearing, every street its own centreline, because at these zooms the reader is not
 * asking "what kind of country is this" but "where am I and what is that building". A symbol would be a lie
 * about geometry the generator actually produced.
 *
 * ### Streets are drawn as gaps, not as lines
 *
 * The pass order is quarter fills, then street surfaces, then roofs. A street is a *pale wide stroke* laid over
 * the quarter fill, which leaves the buildings sitting in the gaps between strokes rather than beside drawn
 * lines. That is how the reference plate reads and it is also self-correcting: the generator lays buildings
 * along streets, so the two fit together without this style having to know how they were placed.
 *
 * ### The country around the town is the atlas's own
 *
 * Paper, coast, woods, rivers and roads are [AtlasStyle]'s passes, drawn here too, so zooming from the atlas
 * into a plan keeps the forests and the ground's colour, and only adds the town. Relief is the exception: the
 * plan draws contour lines instead of the atlas's mountain symbols, see [PlanContours]. The glyphs keep
 * off the town's fields and quarters, so no tree stands on a roof.
 */
class PlanStyle(
  private val palette: PlanPalette = PlanPalette.SLATE,
  atlas: AtlasPalette = AtlasPalette.VIVID
) : MapStyle {

  private val country = AtlasStyle(atlas)

  override val version: Int = VERSION

  override fun render(view: Viewport, inputs: TileInputs): BufferedImage {
    val terrain = country.terrain(view, inputs)
    val image = country.paper(view, inputs, terrain)

    val g = country.pen(image)
    try {
      val features = inputs.featuresIn(view.bounds.expanded(view.metresPerPixel * MARGIN_PIXELS))

      PlanContours.draw(g, view, inputs, terrain)
      country.glyphs(g, view, inputs, keepOffSettlements = true, closeUp = true)
      // Worked ground is what a settlement sits in, so anything drawn over it - a road through the fields, a
      // district that reaches into them - stays legible.
      fields(g, view, features)
      districts(g, view, features)
      country.water(g, view, inputs)
      roads(g, view, features)
      streets(g, view, features)
      fieldTracks(g, view, features)
      bridges(g, view, features)
      buildings(g, view, features)
      walls(g, view, features)
    } finally {
      g.dispose()
    }

    return image
  }

  /**
   * Worked ground, filled and hedged.
   *
   * The furrow bearing each field carries is deliberately not drawn: at the zoom a plan shows a settlement at,
   * a furrow is well under a pixel, and hatching one in would be texture standing for a direction rather than
   * the direction itself. The bearing is there for the chunk tier, which draws the ground a player walks on.
   */
  private fun fields(g: Graphics2D, view: Viewport, features: List<VectorFeature>) {
    val hedge = (HEDGE_METRES / view.metresPerPixel).toFloat()

    for (feature in features) {
      if (feature.kind != FeatureKind.FIELD || feature !is AreaFeature) continue
      if (!MapVisibility.draws(feature.kind, view.metresPerPixel)) continue

      val path = ringPath(view, feature)
      g.color = WaterInk.rgba(palette.field, FIELD_ALPHA)
      g.fill(path)

      if (hedge >= MIN_HEDGE_PIXELS) {
        g.color = WaterInk.rgba(palette.fieldEdge, FIELD_EDGE_ALPHA)
        g.stroke = BasicStroke(hedge, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND)
        g.draw(path)
      }
    }
  }

  private fun districts(g: Graphics2D, view: Viewport, features: List<VectorFeature>) {
    for (feature in features) {
      if (feature.kind != FeatureKind.DISTRICT || feature !is AreaFeature) continue
      if (!MapVisibility.draws(feature.kind, view.metresPerPixel)) continue

      val kind = kindOf(feature) ?: continue
      g.color = if (isOpenSquare(feature, kind)) {
        WaterInk.rgba(palette.street, 1.0)
      } else {
        WaterInk.rgba(palette.districtTone(kind), DISTRICT_ALPHA)
      }
      g.fill(ringPath(view, feature))
    }
  }

  /** A market quarter nobody lives on is the market place itself: paved like the streets that run into it. */
  private fun isOpenSquare(district: AreaFeature, kind: DistrictKind): Boolean {
    if (kind != DistrictKind.MARKET) return false
    val table = district.perimeter ?: return false
    val channel = table.channelNames.indexOf(DistrictChannels.BUILDINGS)
    return channel >= 0 && table.valueAt(channel, 0) < 1.0
  }

  private fun roads(g: Graphics2D, view: Viewport, features: List<VectorFeature>) {
    if (!MapVisibility.draws(FeatureKind.ROAD, view.metresPerPixel)) return

    val pieces = PlanRoads.pieces(view, features)

    // Every casing before any fill, so two roads that meet run together instead of one cutting the other.
    g.color = WaterInk.rgba(palette.wall, ROAD_CASING_ALPHA)
    for (piece in pieces) {
      g.stroke = BasicStroke(piece.pixels + ROAD_CASING_PIXELS * 2f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND)
      g.draw(piece.line)
    }
    for (piece in pieces) {
      g.color = WaterInk.rgba(palette.roadTone(piece.roadClass), 1.0)
      g.stroke = BasicStroke(piece.pixels, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND)
      g.draw(piece.line)
    }
  }

  private fun streets(g: Graphics2D, view: Viewport, features: List<VectorFeature>) {
    // Opaque, or every crossing would show as a brighter blot where two streets lie over each other.
    g.color = WaterInk.rgba(palette.street, 1.0)

    for (feature in features) {
      if (feature.kind != FeatureKind.STREET || feature !is PolylineFeature) continue
      if (!MapVisibility.draws(feature.kind, view.metresPerPixel)) continue

      // A street that carries a road class was never paved: a track between fields. Drawn later, as a line.
      if (RoadClass.of(feature) != null) continue

      val metres = halfWidthMetres(feature) * 2.0
      val pixels = (metres / view.metresPerPixel).coerceAtLeast(MIN_STREET_PIXELS)

      g.stroke = BasicStroke(pixels.toFloat(), BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND)
      g.draw(polylinePath(view, feature))
    }
  }

  /**
   * The tracks between the fields, as the dashed line a walking map draws a field track with.
   *
   * Not as a pale band like a street. A track is a line across open ground, and a band there reads as one more
   * narrow field.
   */
  private fun fieldTracks(g: Graphics2D, view: Viewport, features: List<VectorFeature>) {
    g.color = WaterInk.rgba(palette.fieldTrack, 1.0)
    g.stroke = BasicStroke(TRACK_PIXELS, BasicStroke.CAP_BUTT, BasicStroke.JOIN_ROUND, 1.0f, TRACK_DASH, 0.0f)

    for (feature in features) {
      if (feature.kind != FeatureKind.STREET || feature !is PolylineFeature) continue
      if (RoadClass.of(feature) == null) continue
      if (!MapVisibility.draws(feature.kind, view.metresPerPixel)) continue

      g.draw(polylinePath(view, feature))
    }
  }

  /**
   * A bridge's deck and its two parapets, over the streets.
   *
   * A street is as pale as the water is narrow, so a deck in the street's own tone reads as a street that
   * fords the river. The rails are what say it is a structure. The deck is drawn too, so a road's bridge and
   * a street's look the same: the road stops short of the water and would leave its deck unpaved.
   */
  private fun bridges(g: Graphics2D, view: Viewport, features: List<VectorFeature>) {
    for (feature in features) {
      if (feature.kind != FeatureKind.BRIDGE || feature !is PointMarker) continue
      if (!MapVisibility.draws(FeatureKind.STREET, view.metresPerPixel)) continue

      val alongX = feature.optionalAttribute(BridgeChannels.BEARING_X) ?: continue
      val alongY = feature.optionalAttribute(BridgeChannels.BEARING_Y) ?: continue
      val half = (feature.optionalAttribute(BridgeChannels.SPAN) ?: continue) * 0.5
      val aside = (feature.optionalAttribute(BridgeChannels.HALF_WIDTH) ?: continue)
        .coerceAtLeast(MIN_STREET_PIXELS * 0.5 * view.metresPerPixel)

      fun line(offset: Double): Line2D {
        val x = feature.position.x - alongY * offset
        val y = feature.position.y + alongX * offset
        return Line2D.Double(
          view.screenX(x - alongX * half), view.screenY(y - alongY * half),
          view.screenX(x + alongX * half), view.screenY(y + alongY * half)
        )
      }

      g.color = WaterInk.rgba(palette.street, 1.0)
      g.stroke = BasicStroke((aside * 2.0 / view.metresPerPixel).toFloat(), BasicStroke.CAP_BUTT, BasicStroke.JOIN_ROUND)
      g.draw(line(0.0))

      g.color = WaterInk.rgba(palette.wall, WALL_ALPHA)
      g.stroke = BasicStroke(PARAPET_PIXELS, BasicStroke.CAP_BUTT, BasicStroke.JOIN_ROUND)
      g.draw(line(-aside))
      g.draw(line(aside))
    }
  }

  private fun buildings(g: Graphics2D, view: Viewport, features: List<VectorFeature>) {
    val buildings = features
      .filterIsInstance<FootprintFeature>()
      .filter { it.kind == FeatureKind.BUILDING && MapVisibility.draws(it.kind, view.metresPerPixel) }
    RoofInk.draw(g, view, buildings)
  }

  private fun walls(g: Graphics2D, view: Viewport, features: List<VectorFeature>) {
    g.color = WaterInk.rgba(palette.wall, WALL_ALPHA)

    for (feature in features) {
      if (!MapVisibility.draws(feature.kind, view.metresPerPixel)) continue

      when (feature.kind) {
        FeatureKind.TOWN_WALL -> {
          if (feature !is PolylineFeature) continue
          val metres = halfWidthMetres(feature) * 2.0
          val pixels = (metres / view.metresPerPixel).coerceAtLeast(MIN_WALL_PIXELS)
          g.stroke = BasicStroke(pixels.toFloat(), BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND)
          g.draw(polylinePath(view, feature))
        }

        // A gate is a gap in the wall, so it is drawn as the wall's own tone across the opening rather than as
        // a symbol - the wall pass has already laid the circuit down and this breaks it.
        FeatureKind.GATE -> {
          if (feature !is FootprintFeature) continue
          g.color = WaterInk.rgba(palette.street, 1.0)
          g.fill(cornersPath(view, feature))
          g.color = WaterInk.rgba(palette.wall, WALL_ALPHA)
        }

        else -> Unit
      }
    }
  }

  private fun kindOf(feature: AreaFeature): DistrictKind? {
    val table = feature.perimeter ?: return null
    val channel = table.channelNames.indexOf(DistrictChannels.KIND)
    if (channel < 0) return null

    return DistrictKind.entries.getOrNull(table.valueAt(channel, 0).toInt())
  }

  private fun halfWidthMetres(feature: PolylineFeature): Double {
    val channel = feature.stations.channel(Profiles.CHANNEL_HALF_WIDTH)
    if (channel < 0) return 0.0
    return feature.stations.sample(channel, 0.5)
  }

  private fun ringPath(view: Viewport, feature: AreaFeature): Path2D.Double {
    val path = Path2D.Double()
    for ((i, v) in feature.ring.vertices.withIndex()) {
      val x = view.screenX(v.x)
      val y = view.screenY(v.y)
      if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
    }
    path.closePath()
    return path
  }

  private fun cornersPath(view: Viewport, feature: FootprintFeature): Path2D.Double {
    val path = Path2D.Double()
    for ((i, v) in feature.corners().withIndex()) {
      val x = view.screenX(v.x)
      val y = view.screenY(v.y)
      if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
    }
    path.closePath()
    return path
  }

  private fun polylinePath(view: Viewport, feature: PolylineFeature): Path2D.Double {
    val path = Path2D.Double()
    for ((i, p) in feature.centerline.points.withIndex()) {
      val x = view.screenX(p.x)
      val y = view.screenY(p.y)
      if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
    }
    return path
  }


  companion object {

    /** Bumped whenever any pass changes what it draws. Part of the tile cache key; see [AtlasStyle.VERSION]. */
    const val VERSION = 16

    /**
     * Coarsest zoom the plan style is used at. Above this the atlas draws instead.
     *
     * Matched to `MapVisibility.TOWN_DETAIL`: there is no point choosing this style at a scale where every
     * feature it exists to draw is filtered out.
     */
    const val MAX_METRES_PER_PIXEL = 12.0

    private const val MARGIN_PIXELS = 24.0

    /** Softer than a district, so a field reads as ground rather than as another quarter. */
    private const val FIELD_ALPHA = 0.62
    private const val FIELD_EDGE_ALPHA = 0.5

    /** A hedge is a real width on the ground, so it thins out with the zoom rather than holding a pixel. */
    private const val HEDGE_METRES = 2.5
    private const val MIN_HEDGE_PIXELS = 0.6f

    private const val DISTRICT_ALPHA = 0.85
    private const val PARAPET_PIXELS = 1.4f

    private const val ROAD_CASING_PIXELS = 1.0f
    private const val ROAD_CASING_ALPHA = 0.7
    private const val WALL_ALPHA = 0.95

    private const val MIN_STREET_PIXELS = 1.4

    private const val TRACK_PIXELS = 1.6f
    private val TRACK_DASH = floatArrayOf(6.0f, 4.0f)
    private const val MIN_WALL_PIXELS = 1.8
  }
}
