package net.bestia.zone.cartography.marker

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

  private fun zone(id: String): MapMarker {
    return MapMarker(id, MapMarkerStyle.WAR_ZONE, MapShape.Circle(0.0, 0.0, 1000.0))
  }
}
