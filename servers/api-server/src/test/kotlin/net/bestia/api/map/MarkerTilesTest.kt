package net.bestia.api.map

import io.micrometer.core.instrument.simple.SimpleMeterRegistry
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import net.bestia.api.bus.ZoneClient
import net.bestia.bus.contract.BusReply
import net.bestia.bus.contract.MapMarker
import net.bestia.bus.contract.MapMarkerStyle
import net.bestia.bus.contract.MapPoint
import net.bestia.bus.contract.MapShape
import net.bestia.bus.contract.ZoneAnswer
import net.bestia.bus.contract.ZoneEvent
import net.bestia.bus.contract.ZoneQuery
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals

/** Marker tiles put together from this service's own copy: audience, fog, simplification, and when the zone is asked. */
class MarkerTilesTest {

  private var zoneMarkers = ZoneAnswer.Markers(REVISION, emptyList())
  private var charted = setOf(ZoneAnswer.ChartedBlocks.keyOf(0, 0))

  private val zone = mockk<ZoneClient> {
    every { ask(any(), ZoneQuery.MapMarkers) } answers { BusReply.ok("1", zoneMarkers) }
    every { ask(any(), ZoneQuery.MapMeta) } returns BusReply.ok("2", mapInfo())
    every { ask(ACCOUNT, ZoneQuery.MapCoverage(MASTER)) } answers { BusReply.ok("3", ZoneAnswer.ChartedBlocks(4096.0, charted)) }
  }
  private val store = MarkerStore(zone)
  private val charts = ChartedBlocksCache(zone, SimpleMeterRegistry())
  private val tiles = MarkerTiles(store, charts, zone)

  @Test
  fun `a tile lists the markers on it that its master may see`() {
    zoneMarkers = ZoneAnswer.Markers(
      REVISION,
      listOf(circle("war-zone:1", 100.0), circle("war-zone:2", 9_000.0), circle("treasure-7:1", 100.0, masterId = 99)),
    )

    val ids = tiles.tile(ACCOUNT, MASTER, level = 4, x = 0, y = 0, atLeastRevision = 0).markers.map { it.id }

    assertEquals(listOf("war-zone:1"), ids)
  }

  @Test
  fun `a fogged marker shows only where the master has charted`() {
    zoneMarkers = ZoneAnswer.Markers(REVISION, listOf(circle("ward:1", 100.0, fogged = true), circle("ward:2", 5_000.0, fogged = true)))

    assertEquals(listOf("ward:1"), tiles.tile(ACCOUNT, MASTER, 5, 0, 0, 0).markers.map { it.id })
  }

  @Test
  fun `the zone is asked for markers once, and again only when the copy is behind`() {
    tiles.tile(ACCOUNT, MASTER, 4, 0, 0, 0)
    tiles.tile(ACCOUNT, MASTER, 4, 1, 0, 0)
    verify(exactly = 1) { zone.ask(any(), ZoneQuery.MapMarkers) }

    zoneMarkers = ZoneAnswer.Markers(REVISION + 3, emptyList())
    tiles.tile(ACCOUNT, MASTER, 4, 0, 0, atLeastRevision = REVISION + 3)
    verify(exactly = 2) { zone.ask(any(), ZoneQuery.MapMarkers) }
  }

  @Test
  fun `an event moves the copy on, and a missed one makes the next request pull everything`() {
    val before = tiles.etag(ACCOUNT, MASTER, 4, 0)

    store.apply(ZoneEvent.MapMarkersChanged(ZoneEvent.EVERYBODY, REVISION + 1, listOf(circle("war-zone:1", 100.0)), emptyList()))
    assertNotEquals(before, tiles.etag(ACCOUNT, MASTER, 4, 0))
    assertEquals(listOf("war-zone:1"), tiles.tile(ACCOUNT, MASTER, 4, 0, 0, 0).markers.map { it.id })

    store.apply(ZoneEvent.MapMarkersChanged(ZoneEvent.EVERYBODY, REVISION + 5, emptyList(), listOf("war-zone:1")))
    tiles.tile(ACCOUNT, MASTER, 4, 0, 0, 0)
    verify(exactly = 2) { zone.ask(any(), ZoneQuery.MapMarkers) }
  }

  @Test
  fun `a polygon far out keeps only the points one pixel of the level can show`() {
    val wobbly = (0..100).map { MapPoint(it * 10.0, if (it % 2 == 0) 0.0 else 3.0) } + MapPoint(1_000.0, 1_000.0)
    zoneMarkers = ZoneAnswer.Markers(REVISION, listOf(MapMarker("province:1", MapMarkerStyle.PROVINCE, MapShape.Polygon(wobbly))))

    val near = tiles.tile(ACCOUNT, MASTER, 0, 0, 0, 0).markers.single().points!!
    val far = tiles.tile(ACCOUNT, MASTER, 4, 0, 0, 0).markers.single().points!!

    assertEquals(wobbly.size * 2, near.size)
    assertEquals(listOf(0.0, 0.0, 1_000.0, 0.0, 1_000.0, 1_000.0), far)
  }

  private fun circle(id: String, east: Double, fogged: Boolean = false, masterId: Long? = null): MapMarker {
    return MapMarker(id, MapMarkerStyle.WAR_ZONE, MapShape.Circle(east, 100.0, 50.0), fogged = fogged, masterId = masterId)
  }

  private fun mapInfo(): ZoneAnswer.MapInfo {
    return ZoneAnswer.MapInfo(
      worldMapVersion = "v", tileSize = 256, minLevel = 0, maxLevel = 9, levels = (0..9).toList(),
      worldWidthMetres = 128_000.0, worldHeightMetres = 128_000.0, metresPerVoxel = 1.0,
    )
  }

  private companion object {
    const val ACCOUNT = 5L
    const val MASTER = 7L
    const val REVISION = 1_000L
  }
}
