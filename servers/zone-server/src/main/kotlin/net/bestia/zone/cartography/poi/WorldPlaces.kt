package net.bestia.zone.cartography.poi

import net.bestia.worldgen.core.LayerId
import net.bestia.worldgen.core.World
import net.bestia.worldgen.vector.Aabb
import net.bestia.worldgen.vector.FeatureKind
import net.bestia.worldgen.vector.PointMarker
import net.bestia.zone.cartography.render.MapVisibility
import net.bestia.zone.cartography.render.PlaceInk
import net.bestia.zone.cartography.render.PlaceNames
import net.bestia.zone.cartography.render.PlaceNames.visibleTo
import net.bestia.zone.cartography.tile.TileId

/**
 * The places of a world that a map may show. Play never changes them, so they are listed once. [MapVisibility]
 * decides which kinds a player may learn of at all; whether a player has charted a place is the caller's question.
 */
class WorldPlaces(private val world: World) {

  val all: List<MapPlace> = world.features
    .query(Aabb(0.0, 0.0, world.config.widthMetres, world.config.heightMetres))
    .filterIsInstance<PointMarker>()
    .mapNotNull(::placeOf)

  /** The places inside [tile] that a map of its scale has room for. */
  fun on(tile: TileId): List<MapPlace> {
    val bounds = tile.bounds
    val metresPerPixel = tile.metresPerPixel

    return all.filter {
      ServiceCandidates.inside(bounds, it.x, it.y) &&
          MapVisibility.draws(it.kind, metresPerPixel) &&
          (it.tier == null || metresPerPixel <= it.tier.visibleTo)
    }
  }

  private fun placeOf(marker: PointMarker): MapPlace? {
    if (!MapVisibility.of(marker.kind).isPlace || isDrowned(marker)) return null

    val isSettlement = marker.kind == FeatureKind.SETTLEMENT
    val tier = if (isSettlement) PlaceNames.tierOf(marker) else null
    // A site nobody settled is bare ground, and an abandoned settlement is listed as its ruin.
    if (isSettlement && (tier == null || !PlaceNames.isStanding(world.chronicle, marker))) return null

    return MapPlace(
      id = marker.id.value,
      kind = marker.kind,
      x = marker.position.x,
      y = marker.position.y,
      name = PlaceNames.nameOf(world.chronicle, marker),
      tier = tier,
      poi = PlaceNames.poiKindOf(marker),
    )
  }

  private fun isDrowned(marker: PointMarker): Boolean {
    return PlaceInk.isDrowned(
      world.layers.require(LayerId.ELEVATION),
      world.layers.require(LayerId.LAKE_ID),
      world.layers.require(LayerId.WATER_LEVEL),
      world.config.seaLevel,
      marker,
    )
  }
}
