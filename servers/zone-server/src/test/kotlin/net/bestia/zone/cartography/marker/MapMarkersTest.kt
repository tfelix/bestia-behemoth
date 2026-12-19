package net.bestia.zone.cartography.marker

import net.bestia.bus.BusJson
import net.bestia.bus.contract.MapMarker
import net.bestia.bus.contract.MapMarkerStyle
import net.bestia.bus.contract.MapShape
import net.bestia.bus.contract.ZoneEvent
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class MapMarkersTest {

  private val published = mutableListOf<ZoneEvent.MapMarkersChanged>()
  private val markers = MapMarkers { event -> published.add(event as ZoneEvent.MapMarkersChanged) }

  @Test
  fun `a layer change goes out once, with what came and what went`() {
    markers.replaceLayer("war-zone", listOf(zone("war-zone:1"), zone("war-zone:2")))
    markers.replaceLayer("war-zone", listOf(zone("war-zone:2"), zone("war-zone:3")))

    val change = published.last()
    assertEquals(listOf("war-zone:3"), change.upserts.map { it.id })
    assertEquals(listOf("war-zone:1"), change.removedIds)
    assertEquals(published.first().revision + 1, change.revision)
    assertEquals(ZoneEvent.EVERYBODY, change.accountId)
    assertEquals(setOf("war-zone:2", "war-zone:3"), markers.snapshot().markers.map { it.id }.toSet())
  }

  @Test
  fun `the same layer again changes nothing`() {
    markers.replaceLayer("war-zone", listOf(zone("war-zone:1")))
    markers.replaceLayer("war-zone", listOf(zone("war-zone:1")))

    assertEquals(1, published.size)
  }

  @Test
  fun `another layer is left alone`() {
    markers.replaceLayer("war-zone", listOf(zone("war-zone:1")))
    markers.replaceLayer("ward", emptyList())

    assertEquals(1, published.size)
    assertTrue(markers.snapshot().markers.any { it.id == "war-zone:1" })
  }

  @Test
  fun `a master's own layer goes to that master's account, also when it empties`() {
    val circle = MapMarker("treasure-7:1", MapMarkerStyle.TREASURE, MapShape.Circle(0.0, 0.0, 30.0), masterId = 7, accountId = 70)
    markers.replaceLayer("treasure-7", listOf(circle))
    markers.replaceLayer("treasure-7", emptyList())

    assertEquals(listOf(70L, 70L), published.map { it.accountId })
  }

  @Test
  fun `a marker two nodes list stays until both have dropped it`() {
    markers.replaceLayer("town", listOf(zone("town:1")))
    markers.heard(layerOf(OTHER_NODE, "town", listOf(zone("town:1"))))
    assertEquals(1, published.size)

    markers.replaceLayer("town", emptyList())
    assertEquals(1, published.size)

    markers.heard(layerOf(OTHER_NODE, "town", emptyList()))
    assertEquals(listOf("town:1"), published.last().removedIds)
  }

  @Test
  fun `a marker of another node goes to the api-server too`() {
    markers.heard(layerOf(OTHER_NODE, "ward", listOf(zone("ward:9"))))

    assertEquals(listOf("ward:9"), published.single().upserts.map { it.id })
  }

  @Test
  fun `a node that does not count the revision sends nothing and tells the revision it hears`() {
    var holds = false
    val quiet = MapMarkers(leases = { holds }) { event -> published.add(event as ZoneEvent.MapMarkersChanged) }

    quiet.replaceLayer("war-zone", listOf(zone("war-zone:1")))
    quiet.heard(MapMarkers.News.Revision(41))
    assertTrue(published.isEmpty())
    assertEquals(41, quiet.revision())

    // It takes the count over: everything goes out, at a revision far past the old one.
    holds = true
    quiet.tellAgain()
    assertEquals(listOf("war-zone:1"), published.single().upserts.map { it.id })
    assertTrue(published.single().revision > 42)
  }

  private fun layerOf(nodeId: Int, layer: String, markers: List<MapMarker>): MapMarkers.News.Layer {
    return MapMarkers.News.Layer(nodeId, layer, BusJson.mapper.writeValueAsString(markers))
  }

  private fun zone(id: String): MapMarker {
    return MapMarker(id, MapMarkerStyle.WAR_ZONE, MapShape.Circle(0.0, 0.0, 1000.0))
  }

  private companion object {
    const val OTHER_NODE = 9
  }
}
