package net.bestia.api.rest

import net.bestia.api.auth.WebClientAuthFilter.Companion.ACCOUNT_ID
import net.bestia.api.bus.ZoneClient
import net.bestia.api.cache.TileCache
import net.bestia.api.map.MarkerTiles
import net.bestia.api.metrics.ApiRoute
import net.bestia.api.metrics.EndpointMetrics
import net.bestia.bus.contract.BusReply
import net.bestia.bus.contract.ZoneAnswer
import net.bestia.bus.contract.ZoneQuery
import org.springframework.http.CacheControl
import org.springframework.http.HttpHeaders
import org.springframework.http.HttpStatus
import org.springframework.http.MediaType
import org.springframework.http.ResponseEntity
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.RequestAttribute
import org.springframework.web.bind.annotation.RequestHeader
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.RestController
import org.springframework.web.server.ResponseStatusException
import java.time.Duration

/**
 * A master's map, for the web client and the game client: asked of the zone, which renders it from the live
 * world and the master's charts. A 404 means nothing of this tile is charted; a fully charted tile is the same
 * bytes for everyone and immutable; a partly charted one revalidates against its ETag.
 *
 * A place's and a service's id is text here: it uses all 64 bits, more than a JSON number keeps in a browser.
 */
@RestController
@RequestMapping("/v1/web-client/masters/{masterId}/map")
class MapController(
  private val zone: ZoneClient,
  private val tiles: TileCache,
  private val markers: MarkerTiles,
  private val metrics: EndpointMetrics,
) {

  /** [levels] are the zoom levels that have tiles, finest first. A client zooms between these and no others. */
  data class MapMeta(
    val worldMapVersion: String,
    val tileSize: Int,
    val minLevel: Int,
    val maxLevel: Int,
    val levels: List<Int>,
    val worldWidthMetres: Double,
    val worldHeightMetres: Double,
    val metresPerVoxel: Double,
  )

  /** [openFrom] and [openTo] are game hours, null for something with no hours. */
  data class Service(
    val id: String,
    val kind: String,
    val business: String?,
    val x: Double,
    val y: Double,
    val settlement: String?,
    val openFrom: Int?,
    val openTo: Int?,
  )

  data class Place(
    val id: String,
    val kind: String,
    val x: Double,
    val y: Double,
    val name: String?,
    val tier: String?,
    val poi: String?,
  )

  data class MapLayers(val tiles: List<TileLayers>)

  /** Not [charted]: nothing of the tile is. [shared]: all of it is. */
  data class TileLayers(
    val x: Long,
    val y: Long,
    val charted: Boolean,
    val shared: Boolean,
    val places: List<Place>,
    val services: List<Service>,
    val markers: List<MarkerTiles.Marker>,
  )

  data class MapRegions(val regions: List<MapRegion>)

  /**
   * [x] and [y] are a spot deep inside the part the master has charted, [spanMetres] the side of a square of that
   * part's area.
   */
  data class MapRegion(
    val id: Int,
    val name: String,
    val x: Double,
    val y: Double,
    val water: Boolean,
    val spanMetres: Double,
  )

  @GetMapping("/meta")
  fun meta(@RequestAttribute(ACCOUNT_ID) accountId: Long, @PathVariable masterId: Long): MapMeta {
    val info = zone.ask(accountId, ZoneQuery.MapMeta).answerOrThrow<ZoneAnswer.MapInfo>()
    metrics.outcome(ApiRoute.MAP_META, EndpointMetrics.Outcome.SERVED_FROM_ZONE)

    return MapMeta(
      info.worldMapVersion,
      info.tileSize,
      info.minLevel,
      info.maxLevel,
      info.levels,
      info.worldWidthMetres,
      info.worldHeightMetres,
      info.metresPerVoxel,
    )
  }

  /**
   * What lies over the pictures of [tiles] (`x.y,x.y,...`): places and services from the zone, markers from this
   * service's own copy. [rev] is the marker revision the game last heard of; a copy behind it is brought up to date
   * first. Always revalidated: a service can be knocked down and a marker can move.
   */
  @GetMapping("/layers/{level}")
  fun layers(
    @RequestAttribute(ACCOUNT_ID) accountId: Long,
    @PathVariable masterId: Long,
    @PathVariable level: Int,
    @RequestParam tiles: String,
    @RequestParam(required = false) rev: Long?,
    @RequestHeader(HttpHeaders.IF_NONE_MATCH, required = false) ifNoneMatch: String?,
  ): ResponseEntity<MapLayers> {
    val asked = tilesOf(tiles)
    // Before the markers are read: a tag older than its body costs one more download, a newer one pins a stale body.
    val markerEtag = markers.etag(accountId, masterId, level, rev ?: 0)

    val reply = zone.ask(accountId, ZoneQuery.MapLayers(masterId, level, asked, zonePartOf(ifNoneMatch, markerEtag)))
    val layers = reply.answerOrThrow<ZoneAnswer.MapLayers>()
    val etag = layersEtag(layers.etag, markerEtag)
    val revalidate = CacheControl.noCache().cachePrivate()

    if (reply.status == BusReply.Status.NOT_MODIFIED) {
      metrics.outcome(ApiRoute.MAP_LAYERS, EndpointMetrics.Outcome.CLIENT_304)
      return ResponseEntity.status(HttpStatus.NOT_MODIFIED).eTag(etag).cacheControl(revalidate).build()
    }

    metrics.outcome(ApiRoute.MAP_LAYERS, EndpointMetrics.Outcome.SERVED_FROM_ZONE)
    val listed = layers.tiles.map {
      TileLayers(
        x = it.x,
        y = it.y,
        charted = it.charted,
        shared = it.shared,
        places = it.places.map(::placeOf),
        services = it.services.map(::serviceOf),
        markers = markers.on(accountId, masterId, level, it.x, it.y),
      )
    }
    return ResponseEntity.ok().eTag(etag).cacheControl(revalidate).body(MapLayers(listed))
  }

  /** The named regions the master has charted some of. Changes only with their charts. */
  @GetMapping("/regions")
  fun regions(
    @RequestAttribute(ACCOUNT_ID) accountId: Long,
    @PathVariable masterId: Long,
    @RequestHeader(HttpHeaders.IF_NONE_MATCH, required = false) ifNoneMatch: String?,
  ): ResponseEntity<MapRegions> {
    val reply = zone.ask(accountId, ZoneQuery.MapRegions(masterId, ifNoneMatch))
    val answer = reply.answerOrThrow<ZoneAnswer.MapRegions>()
    val revalidate = CacheControl.noCache().cachePrivate()

    if (reply.status == BusReply.Status.NOT_MODIFIED) {
      metrics.outcome(ApiRoute.MAP_REGIONS, EndpointMetrics.Outcome.CLIENT_304)
      return ResponseEntity.status(HttpStatus.NOT_MODIFIED).eTag(answer.etag).cacheControl(revalidate).build()
    }

    metrics.outcome(ApiRoute.MAP_REGIONS, EndpointMetrics.Outcome.SERVED_FROM_ZONE)
    val regions = answer.regions.map { MapRegion(it.id, it.name, it.x, it.y, it.water, it.spanMetres) }
    return ResponseEntity.ok().eTag(answer.etag).cacheControl(revalidate).body(MapRegions(regions))
  }

  @GetMapping("/t/{level}/{x}/{y}.png")
  fun tile(
    @RequestAttribute(ACCOUNT_ID) accountId: Long,
    @PathVariable masterId: Long,
    @PathVariable level: Int,
    @PathVariable x: Long,
    @PathVariable y: Long,
    @RequestHeader(HttpHeaders.IF_NONE_MATCH, required = false) ifNoneMatch: String?,
  ): ResponseEntity<ByteArray> {
    val path = "$level/$x/$y"
    val held = tiles.knownEtag(masterId, path)?.takeIf { tiles.bytes(it) != null }
    val reply = zone.ask(accountId, ZoneQuery.MapTile(masterId, level, x, y, ifNoneMatch ?: held))
    val tile = reply.answerOrThrow<ZoneAnswer.Tile>()

    if (reply.status == BusReply.Status.OK) {
      tiles.remember(masterId, path, tile.etag, reply.body)
      metrics.outcome(ApiRoute.MAP_TILE, EndpointMetrics.Outcome.SERVED_FROM_ZONE)
      metrics.bodySent(ApiRoute.MAP_TILE, reply.body.size)
      return png(tile, reply.body)
    }

    if (ifNoneMatch == tile.etag) {
      metrics.outcome(ApiRoute.MAP_TILE, EndpointMetrics.Outcome.CLIENT_304)
      return ResponseEntity.status(HttpStatus.NOT_MODIFIED).eTag(tile.etag).cacheControl(cacheControl(tile.shared)).build()
    }

    // Not modified against the copy this service holds, so the bytes are here - unless the cache let them go
    // between the check above and now, in which case the zone is asked once more, unconditionally.
    val cached = tiles.bytes(tile.etag)
    if (cached != null) {
      metrics.outcome(ApiRoute.MAP_TILE, EndpointMetrics.Outcome.CACHE_REVALIDATED)
      metrics.bodySent(ApiRoute.MAP_TILE, cached.size)
      tiles.remember(masterId, path, tile.etag, cached)
      return png(tile, cached)
    }

    // Under its own tag: the master's charts may have changed since the first answer.
    val again = zone.ask(accountId, ZoneQuery.MapTile(masterId, level, x, y, null))
    val fresh = again.answerOrThrow<ZoneAnswer.Tile>()
    metrics.outcome(ApiRoute.MAP_TILE, EndpointMetrics.Outcome.EVICTED_REFETCH)
    metrics.bodySent(ApiRoute.MAP_TILE, again.body.size)
    tiles.remember(masterId, path, fresh.etag, again.body)
    return png(fresh, again.body)
  }

  /**
   * Where a species the master has seen lives, to lay over the tile of the same path. Never cached publicly: who may
   * see it depends on the master's compendium, not only on the charts.
   */
  @GetMapping("/h/{speciesId}/{level}/{x}/{y}.png")
  fun habitat(
    @RequestAttribute(ACCOUNT_ID) accountId: Long,
    @PathVariable masterId: Long,
    @PathVariable speciesId: Long,
    @PathVariable level: Int,
    @PathVariable x: Long,
    @PathVariable y: Long,
    @RequestHeader(HttpHeaders.IF_NONE_MATCH, required = false) ifNoneMatch: String?,
  ): ResponseEntity<ByteArray> {
    val reply = zone.ask(accountId, ZoneQuery.HabitatTile(masterId, speciesId, level, x, y, ifNoneMatch))
    val tile = reply.answerOrThrow<ZoneAnswer.Tile>()
    val revalidate = CacheControl.noCache().cachePrivate()

    if (reply.status == BusReply.Status.NOT_MODIFIED) {
      metrics.outcome(ApiRoute.MAP_HABITAT, EndpointMetrics.Outcome.CLIENT_304)
      return ResponseEntity.status(HttpStatus.NOT_MODIFIED).eTag(tile.etag).cacheControl(revalidate).build()
    }

    metrics.outcome(ApiRoute.MAP_HABITAT, EndpointMetrics.Outcome.SERVED_FROM_ZONE)
    metrics.bodySent(ApiRoute.MAP_HABITAT, reply.body.size)
    return ResponseEntity.ok().eTag(tile.etag).cacheControl(revalidate).contentType(MediaType.IMAGE_PNG).body(reply.body)
  }

  /** A place, the region it lies in and its standing services, all as charted; what a tap on a town shows. */
  data class PlaceDetail(val place: Place, val region: String?, val services: List<Service>)

  @GetMapping("/places/{placeId}")
  fun place(
    @RequestAttribute(ACCOUNT_ID) accountId: Long,
    @PathVariable masterId: Long,
    @PathVariable placeId: String,
  ): PlaceDetail {
    val id = placeId.toLongOrNull() ?: throw ResponseStatusException(HttpStatus.BAD_REQUEST, "No place id: $placeId")
    val detail = zone.ask(accountId, ZoneQuery.MapPlace(masterId, id)).answerOrThrow<ZoneAnswer.PlaceDetail>()
    return PlaceDetail(
      placeOf(detail.place),
      detail.region,
      detail.services.map(::serviceOf),
    )
  }

  /** Charted places whose names contain [q], best first, for the map's search box. */
  @GetMapping("/find")
  fun find(
    @RequestAttribute(ACCOUNT_ID) accountId: Long,
    @PathVariable masterId: Long,
    @RequestParam q: String,
  ): List<Place> {
    val found = zone.ask(accountId, ZoneQuery.MapFind(masterId, q)).answerOrThrow<ZoneAnswer.Found>()
    return found.places.map(::placeOf)
  }

  private fun placeOf(place: ZoneAnswer.MapPlace): Place {
    return Place(place.id.toString(), place.kind, place.x, place.y, place.name, place.tier, place.poi)
  }

  private fun serviceOf(service: ZoneAnswer.MapService): Service {
    return Service(
      service.id.toString(),
      service.kind,
      service.business,
      service.x,
      service.y,
      service.settlement,
      service.openFrom,
      service.openTo,
    )
  }

  /** Reads `x.y,x.y,...`. */
  private fun tilesOf(text: String): List<ZoneQuery.MapLayers.TileAt> {
    val tiles = text.split(',')
    if (tiles.size > MAX_LAYER_TILES) {
      throw ResponseStatusException(HttpStatus.BAD_REQUEST, "At most $MAX_LAYER_TILES tiles at once")
    }

    return tiles.map { tile ->
      val parts = tile.split('.')
      val x = parts.first().toLongOrNull()
      val y = parts.last().toLongOrNull()
      if (parts.size != 2 || x == null || y == null) {
        throw ResponseStatusException(HttpStatus.BAD_REQUEST, "Not a tile: '$tile'")
      }
      ZoneQuery.MapLayers.TileAt(x, y)
    }
  }

  /** The zone's half of a [layersEtag] whose markers are still current, else null: then the body is needed anyway. */
  private fun zonePartOf(etag: String?, markerEtag: String): String? {
    val markerPart = "+${markerEtag.trim('"')}\""
    return etag?.takeIf { it.endsWith(markerPart) }?.let { it.removeSuffix(markerPart) + '"' }
  }

  private fun layersEtag(zoneEtag: String, markerEtag: String): String {
    return "\"${zoneEtag.trim('"')}+${markerEtag.trim('"')}\""
  }

  private fun png(tile: ZoneAnswer.Tile, bytes: ByteArray): ResponseEntity<ByteArray> {
    return ResponseEntity.ok()
      .eTag(tile.etag)
      .cacheControl(cacheControl(tile.shared))
      .contentType(MediaType.IMAGE_PNG)
      .body(bytes)
  }

  /** As the zone's own tile endpoint: shared tiles never change under their key, masked ones always revalidate. */
  private fun cacheControl(shared: Boolean): CacheControl {
    if (shared) {
      return CacheControl.maxAge(Duration.ofDays(IMMUTABLE_DAYS)).cachePublic().immutable()
    }
    return CacheControl.noCache().cachePrivate()
  }

  private companion object {
    const val IMMUTABLE_DAYS = 365L

    /** More than a screen shows. Keeps the address short and one answer small. */
    const val MAX_LAYER_TILES = 64
  }
}
