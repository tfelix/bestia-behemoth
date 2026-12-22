package net.bestia.api.map

import com.github.benmanes.caffeine.cache.Cache
import com.github.benmanes.caffeine.cache.Caffeine
import java.util.UUID
import net.bestia.api.bus.ZoneClient
import net.bestia.api.rest.answerOrThrow
import net.bestia.bus.contract.MapBounds
import net.bestia.bus.contract.MapMarker
import net.bestia.bus.contract.MapPoint
import net.bestia.bus.contract.MapShape
import net.bestia.bus.contract.ZoneAnswer
import net.bestia.bus.contract.ZoneEvent
import net.bestia.bus.contract.ZoneQuery
import org.springframework.stereotype.Component
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow

/**
 * The markers one master sees on one map tile, put together here from [MarkerStore] and [ChartedBlocksCache]
 * without asking the zone. Tiles are the map's own: level `L` is `2^L` metres per pixel.
 */
@Component
class MarkerTiles(
  private val store: MarkerStore,
  private val charts: ChartedBlocksCache,
  private val zone: ZoneClient,
) {

  /** A marker as the clients draw it: a circle, or a polygon as `[east0, north0, east1, north1, ...]`. */
  data class Marker(
    val id: String,
    val style: String,
    val label: String?,
    val east: Double?,
    val north: Double?,
    val radius: Double?,
    val points: List<Double>?,
  )

  private val tileSize: Int by lazy {
    zone.ask(ZoneEvent.EVERYBODY, ZoneQuery.MapMeta).answerOrThrow<ZoneAnswer.MapInfo>().tileSize
  }

  private val simplified: Cache<Pair<MapShape.Polygon, Int>, List<Double>> = Caffeine.newBuilder()
    .maximumSize(MAX_SIMPLIFIED)
    .build()

  /**
   * Names the marker revision and the master's charts, so a 304 needs neither markers nor shapes. Brings the markers
   * up to [atLeastRevision] first.
   */
  fun etag(accountId: Long, masterId: Long, level: Int, atLeastRevision: Long): String {
    val revision = store.revision(atLeastRevision)
    val charted = charts.of(accountId, masterId)

    return "\"m-$revision-${digestOf(charted.blocks)}-$level\""
  }

  /** The same for the same blocks in any order. A set's own hash is not enough: (12, 12) and (7, 7) both add zero. */
  private fun digestOf(blocks: Set<Long>): String {
    return UUID.nameUUIDFromBytes(blocks.sorted().joinToString().toByteArray()).toString()
  }

  fun on(accountId: Long, masterId: Long, level: Int, x: Long, y: Long): List<Marker> {
    val charted = charts.of(accountId, masterId)
    val bounds = boundsOf(level, x, y)

    return store.within(bounds, masterId)
      .filter { !it.fogged || isCharted(it, bounds, charted) }
      .map { toMarker(it, level) }
  }

  /** Only the part of the marker on this tile counts, so a province is not shown for land charted far away. */
  private fun isCharted(marker: MapMarker, tile: MapBounds, charted: ZoneAnswer.ChartedBlocks): Boolean {
    val shape = marker.shape.bounds()
    val overlap = MapBounds(
      max(shape.west, tile.west), max(shape.south, tile.south), min(shape.east, tile.east), min(shape.north, tile.north),
    )

    return charted.touches(overlap)
  }

  private fun toMarker(marker: MapMarker, level: Int): Marker {
    return when (val shape = marker.shape) {
      is MapShape.Circle -> Marker(marker.id, marker.style.name, marker.label, shape.east, shape.north, shape.radius, null)
      is MapShape.Polygon -> Marker(marker.id, marker.style.name, marker.label, null, null, null, pointsOf(shape, level))
    }
  }

  /** One pixel of the level is as fine as an outline needs to be. */
  private fun pointsOf(polygon: MapShape.Polygon, level: Int): List<Double> {
    return simplified.get(polygon to level) {
      polygon.simplified(metresPerPixel(level)).points.flatMap(::coordinatesOf)
    }
  }

  private fun coordinatesOf(point: MapPoint): List<Double> {
    return listOf(point.east, point.north)
  }

  private fun boundsOf(level: Int, x: Long, y: Long): MapBounds {
    val span = tileSize * metresPerPixel(level)

    return MapBounds(x * span, y * span, (x + 1) * span, (y + 1) * span)
  }

  private fun metresPerPixel(level: Int): Double {
    return 2.0.pow(level)
  }

  private companion object {
    const val MAX_SIMPLIFIED = 20_000L
  }
}
