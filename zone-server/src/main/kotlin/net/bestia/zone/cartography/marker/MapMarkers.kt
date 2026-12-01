package net.bestia.zone.cartography.marker

import net.bestia.bus.EventPublisher
import net.bestia.bus.contract.MapMarker
import net.bestia.bus.contract.ZoneAnswer
import net.bestia.bus.contract.ZoneEvent
import org.springframework.stereotype.Service

/**
 * Every marker of the world map. Producers replace a whole layer at once; each real change raises the revision by
 * one and goes out as one [ZoneEvent.MapMarkersChanged], which the api-server applies to its own copy.
 */
@Service
class MapMarkers(
  private val events: EventPublisher,
) {

  private val markers = HashMap<String, MapMarker>()

  /** Starts at the boot time, so a restarted zone's revisions run past the old ones and every reader pulls anew. */
  private var revision = System.currentTimeMillis()

  /** Replaces every marker of [layer]; a layer whose markers belong to one master must have only that master's. */
  @Synchronized
  fun replaceLayer(layer: String, latest: List<MapMarker>) {
    require(latest.all { it.layer() == layer }) { "Every marker of layer $layer must have an id starting with '$layer:'" }

    val latestById = latest.associateBy { it.id }
    val removed = markers.keys.filter { it.startsWith("$layer:") && it !in latestById }
    val upserts = latest.filter { markers[it.id] != it }
    if (removed.isEmpty() && upserts.isEmpty()) {
      return
    }

    val owner = (upserts + removed.mapNotNull { markers[it] }).firstNotNullOfOrNull { it.accountId }
    removed.forEach { markers.remove(it) }
    upserts.forEach { markers[it.id] = it }
    revision++

    events.publish(ZoneEvent.MapMarkersChanged(owner ?: ZoneEvent.EVERYBODY, revision, upserts, removed))
  }

  @Synchronized
  fun revision(): Long {
    return revision
  }

  @Synchronized
  fun snapshot(): ZoneAnswer.Markers {
    return ZoneAnswer.Markers(revision, markers.values.toList())
  }
}
