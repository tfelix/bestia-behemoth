package net.bestia.api.map

import net.bestia.api.bus.ZoneClient
import net.bestia.api.rest.answerOrThrow
import net.bestia.bus.contract.MapBounds
import net.bestia.bus.contract.MapMarker
import net.bestia.bus.contract.ZoneAnswer
import net.bestia.bus.contract.ZoneEvent
import net.bestia.bus.contract.ZoneQuery
import org.springframework.stereotype.Component

/**
 * This service's copy of every map marker, so a marker tile is answered without asking the zone. Kept current by
 * the zone's [ZoneEvent.MapMarkersChanged] events; a missed one makes the copy stale, and the next request pulls
 * all markers again.
 */
@Component
class MarkerStore(
  private val zone: ZoneClient,
) {

  private var markers: Map<String, MapMarker> = emptyMap()

  /** [NOT_LOADED] until the first pull, and again once an event went missing. */
  private var revision = NOT_LOADED

  /** The revision now held, pulling all markers first when the copy is stale or behind [atLeast]. */
  @Synchronized
  fun revision(atLeast: Long = 0): Long {
    if (revision == NOT_LOADED || revision < atLeast) {
      val answer = zone.ask(ZoneEvent.EVERYBODY, ZoneQuery.MapMarkers).answerOrThrow<ZoneAnswer.Markers>()
      markers = answer.markers.associateBy { it.id }
      revision = answer.revision
    }

    return revision
  }

  /** Applied on the event stream's thread; a gap only marks the copy stale, so that thread never waits on the zone. */
  @Synchronized
  fun apply(event: ZoneEvent.MapMarkersChanged) {
    if (revision == NOT_LOADED || event.revision <= revision) {
      return
    }
    if (event.revision != revision + 1) {
      revision = NOT_LOADED
      return
    }

    markers = markers - event.removedIds.toSet() + event.upserts.associateBy { it.id }
    revision = event.revision
  }

  @Synchronized
  fun within(bounds: MapBounds, viewerMasterId: Long): List<MapMarker> {
    return markers.values.filter { it.isVisibleTo(viewerMasterId) && it.shape.bounds().meets(bounds) }
  }

  private companion object {
    const val NOT_LOADED = -1L
  }
}
