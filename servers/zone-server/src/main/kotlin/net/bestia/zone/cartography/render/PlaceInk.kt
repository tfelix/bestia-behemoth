package net.bestia.zone.cartography.render

import net.bestia.worldgen.civ.SettlementTier
import net.bestia.worldgen.core.FloatLayer
import net.bestia.worldgen.core.IntLayer
import net.bestia.worldgen.render.Viewport
import net.bestia.worldgen.vector.FeatureKind
import net.bestia.worldgen.vector.PointMarker
import net.bestia.worldgen.voxel.SurfaceSampler
import net.bestia.zone.cartography.render.PlaceNames.visibleTo
import java.awt.Font
import java.awt.Graphics2D
import kotlin.math.floor

/**
 * Settlements, ruins and landmarks, with their names.
 *
 * ### A symbol per tier, not a dot scaled by population
 *
 * `viewer/MapRenderer` sizes a settlement dot by `sqrt(population)`, which is right for a diagnostic view -
 * you can read the population off it. A drawn map does the opposite: it gives a city a different *symbol* from
 * a hamlet, because a reader is asking "what kind of place is this" rather than "how many people". Four tiers,
 * four marks, and the mark is the same size at every zoom.
 *
 * ### Where a name comes from
 *
 * [PlaceNames], which is also what `WorldPlaces` asks. It used to be private here, and moved out
 * the moment a second caller existed: two copies of "which channel holds the name seed" would drift, and a
 * town labelled one thing on the atlas and another in the client is not an error any build catches.
 *
 * Generated names are English-only by construction. The localisation path is build-time Godot `tr()` CSVs, so
 * a per-world string can never enter it - see `world/SettlementLoreService`. That is also why labels are drawn
 * here only for the offline tool: a served tile leaves them to the client, which has the font.
 *
 * The symbols of sites are the offline tool's as well. The client draws those itself, from the same list it labels
 * and lets a player hide them by kind, so a tile that carried them too would show each one twice.
 *
 * Note that this draws a name for settlements only, while [PlaceNames.nameOf] answers for built sites too.
 * That is not an oversight to fix by symmetry: a ruin's name belongs beside its symbol at the zoom a player
 * reads it at, and the atlas plate this renders is a world map where those labels would be a thicket. The
 * client labels them instead, over this same ink.
 */
object PlaceInk {

  fun draw(g: Graphics2D, view: Viewport, inputs: TileInputs, palette: AtlasPalette) {
    val features = inputs.featuresIn(view.bounds.expanded(view.metresPerPixel * MARGIN_PIXELS))

    val towns = ArrayList<TownMark>()
    val sites = ArrayList<SiteMark>()

    for (feature in features) {
      if (feature !is PointMarker) continue
      if (!MapVisibility.draws(feature.kind, view.metresPerPixel)) continue
      if (!MapVisibility.of(feature.kind).isPlace) continue
      if (isDrowned(inputs.elevation, inputs.lakeId, inputs.waterLevel, inputs.seaLevel, feature)) continue

      val x = view.screenX(feature.position.x)
      val y = view.screenY(feature.position.y)

      if (feature.kind == FeatureKind.SETTLEMENT) {
        val tier = PlaceNames.tierOf(feature) ?: continue
        if (view.metresPerPixel > tier.visibleTo) continue
        if (!PlaceNames.isStanding(inputs.chronicle, feature)) continue

        towns += TownMark(x, y, tier, PlaceNames.nameOf(inputs.chronicle, feature))
      } else if (inputs.labels) {
        sites += SiteMark(x, y, feature.kind)
      }
    }

    for ((index, mark) in sites.withIndex()) {
      if (isCrowded(mark, index, sites, towns)) continue

      site(g, mark.x, mark.y, mark.kind, palette)
    }

    // Settlements over the sites, and names over everything: the town is what the reader came to find.
    for (town in towns) {
      settlement(g, town.x, town.y, town.tier, palette)
    }

    if (inputs.labels) {
      towns.mapNotNull { town -> town.name?.let { Label(it, town.x, town.y, town.tier) } }
        .sortedByDescending { it.tier.ordinal }
        .forEach { label(g, it, palette) }
    }
  }

  /**
   * Whether a site symbol would sit on something more important, and should be left off entirely.
   *
   * Dropped rather than nudged aside, because a moved symbol is a lie about where the thing is, and dropped
   * rather than drawn under, because a tomb across a city's towers costs the reader the city and tells them
   * nothing about the tomb. It resolves itself as the map is zoomed: these are pixel distances between fixed
   * world positions, so the same pair that collides at world scale has room two levels in and both appear.
   *
   * Settlements are never tested against anything - they always win. Between two sites the earlier in
   * `featuresIn` order wins, which is `(priority, id)` and therefore stable. Both comparisons are pairwise
   * against the full candidate list rather than against what survived, so a tile edge cannot change the
   * answer for a symbol standing near it.
   */
  private fun isCrowded(mark: SiteMark, index: Int, sites: List<SiteMark>, towns: List<TownMark>): Boolean {
    for (town in towns) {
      if (overlaps(mark.x, mark.y, SITE_RADIUS, town.x, town.y, town.tier.radius)) return true
    }

    for (earlier in 0 until index) {
      val rival = sites[earlier]
      if (overlaps(mark.x, mark.y, SITE_RADIUS, rival.x, rival.y, SITE_RADIUS)) return true
    }

    return false
  }

  private fun overlaps(
    ax: Double,
    ay: Double,
    ar: Double,
    bx: Double,
    by: Double,
    br: Double
  ): Boolean {
    val reach = (ar + br) * CROWDING
    val dx = ax - bx
    val dy = ay - by

    return dx * dx + dy * dy < reach * reach
  }

  private class SiteMark(val x: Double, val y: Double, val kind: FeatureKind)

  private class TownMark(val x: Double, val y: Double, val tier: SettlementTier, val name: String?)

  /**
   * Whether the place stands under water, and so is not a place anyone has seen.
   *
   * Volcanism is the case that forces this. Hotspots are placed on the crust rather than on the land, so a
   * world has seamounts as well as mountains, and the vent symbol was being drawn in open ocean hundreds of
   * metres above its own cone - which reads as a mistake rather than as a seamount, because a map at this
   * scale has no way to say "this is below you".
   *
   * Applied to every site rather than to volcanism alone. [MapVisibility] decides what a player may learn;
   * this decides what there is to see. Never a settlement: none is founded in water, but one on the shore can have
   * its middle a hand's breadth below the lake.
   */
  internal fun isDrowned(
    elevation: FloatLayer, lakeId: IntLayer, waterLevel: FloatLayer, seaLevel: Double, marker: PointMarker
  ): Boolean {
    if (marker.kind == FeatureKind.SETTLEMENT) return false

    val metresPerCell = elevation.region.resolution.metresPerCell
    val cellX = floor(marker.position.x / metresPerCell).toInt()
    val cellY = floor(marker.position.y / metresPerCell).toInt()
    if (!elevation.region.contains(cellX, cellY)) return true

    val ground = elevation.sampleBicubic(marker.position.x, marker.position.y)
    val standing = SurfaceSampler.standingWaterAt(lakeId, waterLevel, seaLevel, marker.position.x, marker.position.y)
    return ground.isNaN() || ground < standing
  }

  internal fun settlement(g: Graphics2D, x: Double, y: Double, tier: SettlementTier, palette: AtlasPalette) {
    PlaceSymbols.settlement(g, x, y, tier, tier.radius, palette)
  }

  internal fun site(g: Graphics2D, x: Double, y: Double, kind: FeatureKind, palette: AtlasPalette) {
    PlaceSymbols.site(g, x, y, kind, SITE_RADIUS, palette)
  }

  private fun label(g: Graphics2D, label: Label, palette: AtlasPalette) {
    g.font = Font(Font.SERIF, Font.PLAIN, label.tier.labelPoints)
    val metrics = g.fontMetrics
    val width = metrics.stringWidth(label.text)

    val x = label.x - width / 2.0
    val y = label.y - label.tier.labelOffset

    // A halo of paper behind the text, so a name over hatching or a forest stays readable without a box.
    g.color = WaterInk.rgba(palette.paper, LABEL_HALO_ALPHA)
    for (dx in -1..1) {
      for (dy in -1..1) {
        if (dx == 0 && dy == 0) continue
        g.drawString(label.text, (x + dx).toFloat(), (y + dy).toFloat())
      }
    }

    g.color = WaterInk.rgba(palette.ink, LABEL_ALPHA)
    g.drawString(label.text, x.toFloat(), y.toFloat())
  }

  private class Label(val text: String, val x: Double, val y: Double, val tier: SettlementTier)

  private val SettlementTier.labelPoints: Int
    get() = when (this) {
      SettlementTier.CITY -> 13
      SettlementTier.TOWN -> 11
      SettlementTier.VILLAGE -> 9
      SettlementTier.HAMLET -> 8
    }

  private val SettlementTier.labelOffset: Double
    get() = radius + 5.0

  /**
   * How far outside the tile features are gathered, in pixels.
   *
   * Comfortably wider than the widest pair [isCrowded] can compare - a city's fifteen pixels against a site's
   * six - because a symbol inside the tile must see every mark that could suppress it, including ones whose
   * own centres fall outside. Too narrow and a tomb beside a city would be drawn on one tile and dropped on
   * the next.
   */
  private const val MARGIN_PIXELS = 40.0

  /** How close two symbols may come, as a share of their combined radii, before the lesser is dropped. */
  private const val CROWDING = 1.05

  /**
   * Half-width of each tier's symbol, in pixels, at every zoom.
   *
   * A town has to stand out of the woods and ranges drawn around it, which are dense, and be big enough to aim a
   * click or a hover at. The client lifts each name clear of these radii by hand: `map_view.gd` `_LABEL_OFFSETS`.
   */
  private val SettlementTier.radius: Double
    get() = when (this) {
      SettlementTier.CITY -> 15.0
      SettlementTier.TOWN -> 11.0
      SettlementTier.VILLAGE -> 8.5
      SettlementTier.HAMLET -> 5.0
    }

  private const val SITE_RADIUS = 6.3

  private const val LABEL_ALPHA = 0.95
  private const val LABEL_HALO_ALPHA = 0.75
}
