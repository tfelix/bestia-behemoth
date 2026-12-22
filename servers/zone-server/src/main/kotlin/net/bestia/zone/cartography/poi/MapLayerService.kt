package net.bestia.zone.cartography.poi

import net.bestia.worldgen.vector.Aabb
import net.bestia.worldgen.vector.FeatureKind
import net.bestia.zone.cartography.chart.ChartedGround
import net.bestia.zone.cartography.coverage.AreaCoverage
import net.bestia.zone.cartography.coverage.Coverage
import net.bestia.zone.cartography.render.MapVisibility
import net.bestia.zone.cartography.tile.MapTileService
import net.bestia.zone.cartography.tile.TileId
import net.bestia.zone.world.WorldService
import org.springframework.stereotype.Service
import java.util.UUID

/** What lies over the pictures of the map, as far as a master has charted it: the world's places and its services. */
@Service
class MapLayerService(
  private val worldService: WorldService,
  private val tiles: MapTileService,
  private val charted: ChartedGround,
  private val pois: MapPoiIndex,
) {

  /** [tiles] in the order asked, or null when the asker's copy is current. */
  class Layers(val etag: String, val tiles: List<TileLayers>?)

  /** [isWhole] is a tile charted from edge to edge: its [places] can never change. */
  class TileLayers(
    val id: TileId,
    val isCharted: Boolean,
    val isWhole: Boolean,
    val places: List<MapPlace>,
    val services: List<MapPoi>,
  )

  /** A place, and the services standing in it as the world now is. */
  class PlaceDetail(val place: MapPlace, val services: List<MapPoi>)

  /** Built on first use: the world is not generated until `WorldService.load`. */
  private val places: WorldPlaces by lazy { WorldPlaces(worldService.generated.world) }

  /**
   * What is on each tile of [ids]. A tile with nothing charted, or outside the world, is listed as not charted.
   *
   * @throws IllegalArgumentException for a level the map does not serve
   */
  fun layers(masterId: Long, ids: List<TileId>, ifNoneMatch: String?): Layers {
    val coverage = charted.of(masterId)
    val areas = ids.map { if (tiles.holds(it)) coverage.coverageOf(it.bounds) else AreaCoverage.None }
    // Read before the lists: a tag older than its body costs one more download, a newer one would pin a stale body.
    val etag = etagOf(ids, areas, pois.revision)
    if (etag == ifNoneMatch) return Layers(etag, null)

    return Layers(etag, ids.zip(areas) { id, area -> layersOn(id, area, coverage) })
  }

  /**
   * The charted places whose names contain [text]: names that start with it first, then shorter names. Empty for a
   * [text] too short to mean anything. At any zoom, so it also finds a hamlet too small to label.
   */
  fun find(masterId: Long, text: String, limit: Int): List<MapPlace> {
    val wanted = text.trim()
    if (wanted.length < MIN_FIND_LENGTH) return emptyList()

    val coverage = charted.of(masterId)

    return places.all
      .mapNotNull { place -> place.name?.let { it to place } }
      .filter { (name, place) -> name.contains(wanted, ignoreCase = true) && coverage.contains(place.x, place.y) }
      .sortedWith(compareBy({ !it.first.startsWith(wanted, ignoreCase = true) }, { it.first.length }, { it.second.id }))
      .take(limit)
      .map { it.second }
  }

  /** The named place [placeId] and its charted services, or null when the master has not charted the place itself. */
  fun placeDetail(masterId: Long, placeId: Long): PlaceDetail? {
    val place = places.all.firstOrNull { it.id == placeId && it.name != null } ?: return null
    val coverage = charted.of(masterId)
    if (!coverage.contains(place.x, place.y)) return null

    val around = Aabb(place.x, place.y, place.x, place.y).expanded(SERVICE_REACH_METRES)
    val services = pois.liveIn(around)
      .filter { it.settlement == place.name && coverage.contains(it.x, it.y) }
      .sortedWith(compareBy({ it.kind.ordinal }, { it.business.orEmpty() }))
    return PlaceDetail(place, services)
  }

  private fun layersOn(id: TileId, area: AreaCoverage, coverage: Coverage): TileLayers {
    if (area == AreaCoverage.None) {
      return TileLayers(id, isCharted = false, isWhole = false, emptyList(), emptyList())
    }

    // Further out than a glyph per shop has room for, only the landmarks are listed.
    val listsEveryKind = MapVisibility.draws(FeatureKind.BUSINESS, id.metresPerPixel)

    return TileLayers(
      id,
      isCharted = true,
      isWhole = area == AreaCoverage.Full,
      places = places.on(id).filter { coverage.contains(it.x, it.y) },
      services = pois.liveIn(id.bounds)
        .filter { (listsEveryKind || it.kind.isLandmark) && coverage.contains(it.x, it.y) },
    )
  }

  /** Hashed, because 64 tiles with a digest each make too long a header. */
  private fun etagOf(ids: List<TileId>, areas: List<AreaCoverage>, revision: Long): String {
    val seen = ids.zip(areas) { id, area ->
      val charted = when (area) {
        AreaCoverage.None -> "none"
        AreaCoverage.Full -> "full"
        is AreaCoverage.Partial -> area.digest.toString()
      }
      "$id $charted"
    }
    val hash = UUID.nameUUIDFromBytes(seen.joinToString().toByteArray())

    return "\"${tiles.worldKey}-l-$hash-r$revision\""
  }

  private companion object {
    /** Shorter than this, a search matches half the world. */
    const val MIN_FIND_LENGTH = 2

    /** Wider than a city's footprint, so every service a settlement has is inside it. */
    const val SERVICE_REACH_METRES = 2_000.0
  }
}
