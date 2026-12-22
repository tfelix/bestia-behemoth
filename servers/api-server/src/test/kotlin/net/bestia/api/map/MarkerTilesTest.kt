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
  private var now = 0L
  private val store = MarkerStore(zone) { now }
  private val charts = ChartedBlocksCache(zone, SimpleMeterRegistry())
  private val tiles = MarkerTiles(store, charts, zone)

  @Test
  fun `a tile lists the markers on it that its master may see`() {
    zoneMarkers = ZoneAnswer.Markers(
      REVISION,
      listOf(circle("war-zone:1", 100.0), circle("war-zone:2", 9_000.0), circle("treasure-7:1", 100.0, masterId = 99)),
    )

    val ids = markersOn(level = 4, x = 0, y = 0).map { it.id }

    assertEquals(listOf("war-zone:1"), ids)
  }

  @Test
  fun `a fogged marker shows only where the master has charted`() {
    zoneMarkers = ZoneAnswer.Markers(REVISION, listOf(circle("ward:1", 100.0, fogged = true), circle("ward:2", 5_000.0, fogged = true)))

    assertEquals(listOf("ward:1"), markersOn(5, 0, 0).map { it.id })
  }

  @Test
  fun `the zone is asked for markers once, and again only when the copy is behind`() {
    markersOn(4, 0, 0)
    markersOn(4, 1, 0)
    verify(exactly = 1) { zone.ask(any(), ZoneQuery.MapMarkers) }

    zoneMarkers = ZoneAnswer.Markers(REVISION + 3, emptyList())
    tiles.etag(ACCOUNT, MASTER, 4, atLeastRevision = REVISION + 3)
    verify(exactly = 2) { zone.ask(any(), ZoneQuery.MapMarkers) }
  }

  @Test
  fun `a revision the zone does not have yet makes the copy pull once a second at most`() {
    repeat(3) { tiles.etag(ACCOUNT, MASTER, 4, atLeastRevision = Long.MAX_VALUE) }
    verify(exactly = 1) { zone.ask(any(), ZoneQuery.MapMarkers) }

    now += 1_000_000_000L
    tiles.etag(ACCOUNT, MASTER, 4, atLeastRevision = Long.MAX_VALUE)
    verify(exactly = 2) { zone.ask(any(), ZoneQuery.MapMarkers) }
  }

  @Test
  fun `every block charted changes the tag`() {
    val before = tiles.etag(ACCOUNT, MASTER, 4, 0)

    // Its key hashes to zero, so a hash of the whole set would not see it.
    charted = charted + ZoneAnswer.ChartedBlocks.keyOf(12, 12)
    charts.forget(MASTER)

    assertNotEquals(before, tiles.etag(ACCOUNT, MASTER, 4, 0))
  }

  @Test
  fun `an event moves the copy on, and a missed one makes the next request pull everything`() {
    val before = tiles.etag(ACCOUNT, MASTER, 4, 0)

    store.apply(ZoneEvent.MapMarkersChanged(ZoneEvent.EVERYBODY, REVISION + 1, listOf(circle("war-zone:1", 100.0)), emptyList()))
    assertNotEquals(before, tiles.etag(ACCOUNT, MASTER, 4, 0))
    assertEquals(listOf("war-zone:1"), markersOn(4, 0, 0).map { it.id })

    store.apply(ZoneEvent.MapMarkersChanged(ZoneEvent.EVERYBODY, REVISION + 5, emptyList(), listOf("war-zone:1")))
    markersOn(4, 0, 0)
    verify(exactly = 2) { zone.ask(any(), ZoneQuery.MapMarkers) }
  }

  @Test
  fun `a polygon far out keeps only the points one pixel of the level can show`() {
    val wobbly = (0..100).map { MapPoint(it * 10.0, if (it % 2 == 0) 0.0 else 3.0) } + MapPoint(1_000.0, 1_000.0)
    zoneMarkers = ZoneAnswer.Markers(REVISION, listOf(MapMarker("province:1", MapMarkerStyle.PROVINCE, MapShape.Polygon(wobbly))))

    val near = markersOn(0, 0, 0).single().points!!
    val far = markersOn(4, 0, 0).single().points!!

    assertEquals(wobbly.size * 2, near.size)
    assertEquals(listOf(0.0, 0.0, 1_000.0, 0.0, 1_000.0, 1_000.0), far)
  }

  /** As a request reads them: the ETag first, which brings the copy up to date. */
  private fun markersOn(level: Int, x: Long, y: Long): List<MarkerTiles.Marker> {
    tiles.etag(ACCOUNT, MASTER, level, atLeastRevision = 0)
    return tiles.on(ACCOUNT, MASTER, level, x, y)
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
