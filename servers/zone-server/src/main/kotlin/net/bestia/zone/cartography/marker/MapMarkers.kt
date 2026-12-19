package net.bestia.zone.cartography.marker

import com.fasterxml.jackson.module.kotlin.readValue
import net.bestia.bus.BusJson
import net.bestia.bus.EventPublisher
import net.bestia.bus.contract.MapMarker
import net.bestia.bus.contract.ZoneAnswer
import net.bestia.bus.contract.ZoneEvent
import net.bestia.zone.cluster.JobLeases
import net.bestia.zone.cluster.link.LinkSelf
import net.bestia.zone.cluster.news.NewsListener
import net.bestia.zone.cluster.news.NodeNews
import org.springframework.stereotype.Service

/**
 * Every marker of the world map, of all nodes. Producers replace a whole layer of their node at once, and each
 * node tells the others its layers. One node, the holder of the marker lease, counts the revision: it sends each
 * change as one [ZoneEvent.MapMarkersChanged], which the api-server applies to its own copy.
 */
@Service
class MapMarkers(
  private val leases: JobLeases = JobLeases.ALL_HELD,
  /** Both null on a node that is alone. */
  private val self: LinkSelf? = null,
  private val news: NodeNews? = null,
  private val events: EventPublisher,
) : NewsListener<MapMarkers.News> {

  sealed class News {
    /** [markersJson] is the layer as the bus writes markers, because a marker is a type of the bus. */
    data class Layer(val nodeId: Int, val layer: String, val markersJson: String) : News()

    data class Revision(val revision: Long) : News()
  }

  override val hears = News::class

  private val markers = HashMap<String, MapMarker>()

  /** Which nodes list a marker. Towns and borders are listed by every node; a marker goes when none lists it. */
  private val listedBy = HashMap<String, MutableSet<Int>>()

  private val ownLayers = HashMap<String, List<MapMarker>>()

  /** What the api-server was told so far, while this node counts the revision. */
  private var published: Map<String, MapMarker> = emptyMap()
  private var countsTheRevision = false

  /** Zero until this node counts the revision or hears it: a number of its own would run ahead of the real one. */
  private var revision = 0L

  /** Replaces every marker of [layer]; a layer whose markers belong to one master must have only that master's. */
  @Synchronized
  fun replaceLayer(layer: String, latest: List<MapMarker>) {
    require(latest.all { it.layer() == layer }) { "Every marker of layer $layer must have an id starting with '$layer:'" }

    if (latest.isEmpty()) ownLayers.remove(layer) else ownLayers[layer] = latest
    if (list(selfId(), layer, latest)) tell(layer, latest)
    publishIfCounting()
  }

  @Synchronized
  override fun heard(news: News) {
    when (news) {
      is News.Layer -> list(news.nodeId, news.layer, BusJson.mapper.readValue(news.markersJson))
      is News.Revision -> revision = maxOf(revision, news.revision)
    }
    publishIfCounting()
  }

  /** Tells the other nodes every layer of this node again: a node that started later has not heard them. */
  @Synchronized
  fun tellAgain() {
    ownLayers.forEach(::tell)
    publishIfCounting()
    if (countsTheRevision) news?.tell(News.Revision(revision))
  }

  @Synchronized
  fun revision(): Long {
    return revision
  }

  @Synchronized
  fun snapshot(): ZoneAnswer.Markers {
    return ZoneAnswer.Markers(revision, markers.values.toList())
  }

  /** @return whether the markers or who lists them changed */
  private fun list(nodeId: Int, layer: String, latest: List<MapMarker>): Boolean {
    val latestIds = latest.mapTo(HashSet()) { it.id }
    var changed = false

    val dropped = listedBy.filter { (id, nodes) -> id.startsWith("$layer:") && nodeId in nodes && id !in latestIds }.keys.toList()
    for (id in dropped) {
      val nodes = listedBy.getValue(id)
      nodes.remove(nodeId)
      if (nodes.isEmpty()) {
        listedBy.remove(id)
        markers.remove(id)
      }
      changed = true
    }

    for (marker in latest) {
      val newlyListed = listedBy.getOrPut(marker.id) { HashSet() }.add(nodeId)
      val differs = markers.put(marker.id, marker) != marker
      changed = changed || newlyListed || differs
    }

    return changed
  }

  private fun tell(layer: String, latest: List<MapMarker>) {
    news?.tell(News.Layer(selfId(), layer, BusJson.mapper.writeValueAsString(latest)))
  }

  private fun publishIfCounting() {
    if (!leases.holds(JobLeases.MAP_MARKERS)) {
      countsTheRevision = false
      return
    }

    if (!countsTheRevision) {
      countsTheRevision = true
      // Past every revision a node before this one gave, so the api-server sees a gap and reads all markers anew.
      published = emptyMap()
      revision = maxOf(revision, System.currentTimeMillis())
    }

    val removed = published.keys.filter { it !in markers }
    val upserts = markers.values.filter { published[it.id] != it }
    if (removed.isEmpty() && upserts.isEmpty()) {
      return
    }

    val owner = (upserts + removed.mapNotNull { published[it] }).firstNotNullOfOrNull { it.accountId }
    revision++
    events.publish(ZoneEvent.MapMarkersChanged(owner ?: ZoneEvent.EVERYBODY, revision, upserts, removed))
    published = HashMap(markers)
    news?.tell(News.Revision(revision))
  }

  private fun selfId(): Int {
    return self?.nodeId ?: 0
  }
}
