package net.bestia.zone.webclient.query

import net.bestia.bus.contract.BusReply
import net.bestia.bus.contract.BusReply.Status
import net.bestia.bus.contract.ZoneAnswer
import net.bestia.bus.contract.ZoneQuery
import net.bestia.zone.bestia.BestiaCatalogue
import net.bestia.zone.cartography.chart.ChartedGround
import net.bestia.zone.cartography.chart.ChartedRegionService
import net.bestia.zone.cartography.coverage.Coverage
import net.bestia.zone.cartography.marker.MapMarkers
import net.bestia.zone.cartography.poi.MapLayerService
import net.bestia.zone.cartography.poi.MapPlace
import net.bestia.zone.cartography.poi.MapPoi
import net.bestia.zone.cartography.tile.MapTileService
import net.bestia.zone.cartography.tile.TileId
import net.bestia.zone.cartography.tile.TileRenderPool
import net.bestia.zone.compendium.CompendiumStore
import net.bestia.zone.place.ecs.PlaceRegionService
import org.springframework.stereotype.Service

/**
 * The map, for the web client and the game client alike: tiles, the places and services on them, and the names of
 * the regions, all masked to what the master has charted. A NOT_FOUND means the master has charted none of this
 * tile - and, indistinguishably, that the master is not the asker's.
 *
 * An uncharted tile is never rendered, so nothing about that ground leaves the zone: not its imagery, and not
 * the size of a file that would hint at what is drawn on it.
 */
@Service
class MapQueries(
  private val tiles: MapTileService,
  private val layers: MapLayerService,
  private val chartedRegions: ChartedRegionService,
  private val charted: ChartedGround,
  private val owned: OwnedMasters,
  private val compendium: CompendiumStore,
  private val catalogue: BestiaCatalogue,
  private val regions: PlaceRegionService,
  private val markers: MapMarkers,
) {

  fun meta(correlationId: String): BusReply {
    val meta = tiles.meta()

    return BusReply.ok(
      correlationId,
      ZoneAnswer.MapInfo(
        worldMapVersion = meta.getValue("worldMapVersion") as String,
        tileSize = meta.getValue("tileSize") as Int,
        minLevel = meta.getValue("minLevel") as Int,
        maxLevel = meta.getValue("maxLevel") as Int,
        levels = (meta.getValue("levels") as List<*>).map { it as Int },
        worldWidthMetres = meta.getValue("worldWidthMetres") as Double,
        worldHeightMetres = meta.getValue("worldHeightMetres") as Double,
        metresPerVoxel = meta.getValue("metresPerVoxel") as Double,
      )
    )
  }

  fun tile(correlationId: String, accountId: Long, query: ZoneQuery.MapTile): BusReply {
    owned.find(accountId, query.masterId) ?: return BusReply.of(correlationId, Status.NOT_FOUND)

    return answerWithTile(correlationId) {
      tiles.tile(query.masterId, TileId(query.level, query.x, query.y), query.ifNoneMatch)
    }
  }

  /** A NOT_FOUND too when the master has not seen the species: its habitat is part of what seeing one teaches. */
  fun habitat(correlationId: String, accountId: Long, query: ZoneQuery.HabitatTile): BusReply {
    owned.find(accountId, query.masterId) ?: return BusReply.of(correlationId, Status.NOT_FOUND)
    if (!compendium.hasSeen(query.masterId, query.speciesId)) return BusReply.of(correlationId, Status.NOT_FOUND)
    val species = catalogue.find(query.speciesId) ?: return BusReply.of(correlationId, Status.NOT_FOUND)

    return answerWithTile(correlationId) {
      tiles.habitat(query.masterId, species, TileId(query.level, query.x, query.y), query.ifNoneMatch)
    }
  }

  private fun answerWithTile(correlationId: String, draw: () -> MapTileService.Tile?): BusReply {
    val tile = try {
      draw()
    } catch (e: IllegalArgumentException) {
      return BusReply.of(correlationId, Status.INVALID, e.message)
    } catch (_: TileRenderPool.Unavailable) {
      return BusReply.of(correlationId, Status.BUSY)
    } ?: return BusReply.of(correlationId, Status.NOT_FOUND)

    val answer = ZoneAnswer.Tile(tile.etag, tile.shared)
    val bytes = tile.bytes ?: return BusReply(correlationId, Status.NOT_MODIFIED, answer)
    return BusReply.ok(correlationId, answer, bytes)
  }

  /** A tile with nothing charted is listed as such: a NOT_FOUND here is only a master that is not the asker's. */
  fun layers(correlationId: String, accountId: Long, query: ZoneQuery.MapLayers): BusReply {
    owned.find(accountId, query.masterId) ?: return BusReply.of(correlationId, Status.NOT_FOUND)

    val layers = try {
      layers.layers(query.masterId, query.tiles.map { TileId(query.level, it.x, it.y) }, query.ifNoneMatch)
    } catch (e: IllegalArgumentException) {
      return BusReply.of(correlationId, Status.INVALID, e.message)
    }
    val onTiles = layers.tiles
      ?: return BusReply(correlationId, Status.NOT_MODIFIED, ZoneAnswer.MapLayers(layers.etag, emptyList()))

    val listed = onTiles.map {
      ZoneAnswer.MapLayers.TileLayers(
        x = it.id.tx,
        y = it.id.ty,
        charted = it.isCharted,
        shared = it.isWhole,
        places = it.places.map(::answerOf),
        services = it.services.map(::answerOf),
      )
    }
    return BusReply.ok(correlationId, ZoneAnswer.MapLayers(layers.etag, listed))
  }

  fun regions(correlationId: String, accountId: Long, query: ZoneQuery.MapRegions): BusReply {
    owned.find(accountId, query.masterId) ?: return BusReply.of(correlationId, Status.NOT_FOUND)

    val charted = chartedRegions.regions(query.masterId)
    if (query.ifNoneMatch == charted.etag) {
      return BusReply(correlationId, Status.NOT_MODIFIED, ZoneAnswer.MapRegions(charted.etag, emptyList()))
    }

    val listed = charted.regions.map {
      ZoneAnswer.MapRegions.Region(it.id, it.name, it.x, it.y, water = it.isWater, spanMetres = it.spanMetres)
    }
    return BusReply.ok(correlationId, ZoneAnswer.MapRegions(charted.etag, listed))
  }

  fun markers(correlationId: String): BusReply {
    return BusReply.ok(correlationId, markers.snapshot())
  }

  fun coverage(correlationId: String, accountId: Long, query: ZoneQuery.MapCoverage): BusReply {
    owned.find(accountId, query.masterId) ?: return BusReply.of(correlationId, Status.NOT_FOUND)

    val blocks = charted.of(query.masterId).chartedBlockKeys()
    return BusReply.ok(correlationId, ZoneAnswer.ChartedBlocks(Coverage.BLOCK_METRES, blocks))
  }

  /** A NOT_FOUND is a place the master has not charted, or one that does not exist - indistinguishably. */
  fun place(correlationId: String, accountId: Long, query: ZoneQuery.MapPlace): BusReply {
    owned.find(accountId, query.masterId) ?: return BusReply.of(correlationId, Status.NOT_FOUND)
    val detail = layers.placeDetail(query.masterId, query.placeId)
      ?: return BusReply.of(correlationId, Status.NOT_FOUND)

    val place = detail.place
    return BusReply.ok(
      correlationId,
      ZoneAnswer.PlaceDetail(
        answerOf(place),
        regions.regions.regionAt(place.x, place.y).name,
        detail.services.map(::answerOf),
      )
    )
  }

  fun find(correlationId: String, accountId: Long, query: ZoneQuery.MapFind): BusReply {
    owned.find(accountId, query.masterId) ?: return BusReply.of(correlationId, Status.NOT_FOUND)

    val found = layers.find(query.masterId, query.text, FIND_LIMIT).map(::answerOf)
    return BusReply.ok(correlationId, ZoneAnswer.Found(found))
  }

  private fun answerOf(place: MapPlace): ZoneAnswer.MapPlace {
    return ZoneAnswer.MapPlace(
      place.id, place.kind.name, place.x, place.y, place.name, place.tier?.name, place.poi?.name
    )
  }

  private fun answerOf(service: MapPoi): ZoneAnswer.MapService {
    return ZoneAnswer.MapService(
      service.id,
      service.kind.name,
      service.business,
      service.x,
      service.y,
      service.settlement,
      service.openFrom,
      service.openTo,
    )
  }

  private companion object {
    /** A search box shows a short list; past this the player should type more. */
    const val FIND_LIMIT = 10
  }
}
