package net.bestia.zone.cartography.poi

import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import net.bestia.worldgen.core.WorldWrap
import net.bestia.zone.cartography.CartographyConfig
import net.bestia.zone.cartography.chart.ChartService
import net.bestia.zone.cartography.chart.ChartedGround
import net.bestia.zone.cartography.chart.ChartsChangedEvent
import net.bestia.zone.cartography.coverage.Coverage
import net.bestia.zone.cartography.coverage.SurveyGrid
import net.bestia.zone.cartography.render.MapService
import net.bestia.zone.cartography.tile.MapTileService
import net.bestia.zone.cartography.tile.TileId
import net.bestia.zone.world.GeneratedWorlds
import net.bestia.zone.world.ReadsLargeWorlds
import net.bestia.zone.world.WorldService
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

@ReadsLargeWorlds
class MapLayerServiceTest {

  private val generated = GeneratedWorlds.of(42L)
  private val worldService = mockk<WorldService> {
    every { generated } returns this@MapLayerServiceTest.generated
    every { config } returns this@MapLayerServiceTest.generated.config
  }
  private var coverage = Coverage(SurveyGrid(WorldWrap(generated.config)))
  private val charts = mockk<ChartService> { every { inventoryCoverage(any()) } answers { coverage } }
  private val ground = ChartedGround(charts)
  private val tiles = MapTileService(
    worldService, ground, CartographyConfig(1_000.0, cacheDir = "unused", levels = (0..7).toList()), mockk(relaxed = true)
  )

  private val town = WorldPlaces(generated.world).all.first { it.tier != null }
  private val shop = MapPoi(-7L, MapService.INN, "The Boar", town.x + 10.0, town.y, town.name, 6, 22)
  private val stronghold = MapPoi(-8L, MapService.STRONGHOLD, null, town.x - 10.0, town.y, "Hochvein", null, null)
  private var worldRevision = 1L
  private val pois = mockk<MapPoiIndex> {
    every { revision } answers { worldRevision }
    every { liveIn(any()) } answers {
      listOf(shop, stronghold).filter { ServiceCandidates.inside(firstArg(), it.x, it.y) }
    }
  }
  private val layers = MapLayerService(worldService, tiles, ground, pois)

  @AfterEach
  fun stop() {
    tiles.shutdown()
  }

  @Test
  fun `every tile asked for is answered in order, the uncharted and the ones outside the world empty`() {
    chart(radiusMetres = 300.0)
    val charted = TileId.of(level = 3, town.x, town.y)
    val asked = listOf(TileId(3, 0, 0), charted, TileId(3, -1, 0))

    val answered = layers.layers(MASTER, asked, ifNoneMatch = null).tiles!!

    assertEquals(asked, answered.map { it.id })
    assertEquals(listOf(false, true, false), answered.map { it.isCharted })
    assertTrue(answered.filter { !it.isCharted }.all { it.places.isEmpty() && it.services.isEmpty() })
    assertTrue(answered[1].places.any { it.id == town.id })
    assertEquals(setOf(shop.id, stronghold.id), answered[1].services.map { it.id }.toSet())
    assertFalse(answered[1].isWhole)
  }

  @Test
  fun `nothing on the uncharted part of a tile is listed`() {
    val tile = TileId.of(level = 7, town.x, town.y)
    chartEverything()
    val everything = placesOn(tile)
    assertTrue(everything.size > 1, "a tile with one place shows nothing about the fog")
    assertTrue(layers.layers(MASTER, listOf(tile), null).tiles!!.single().isWhole)

    coverage = Coverage(SurveyGrid(WorldWrap(generated.config)))
    chart(radiusMetres = 300.0)

    val listed = placesOn(tile)
    assertTrue(listed.all { coverage.contains(it.x, it.y) })
    assertTrue(listed.size < everything.size)
  }

  @Test
  fun `zoomed out past the shops only landmarks are listed`() {
    chart(radiusMetres = 300.0)

    val listed = layers.layers(MASTER, listOf(TileId.of(level = 4, town.x, town.y)), null).tiles!!.single()

    assertEquals(listOf(stronghold.id), listed.services.map { it.id })
  }

  @Test
  fun `a current copy is recognised before anything is listed`() {
    chart(radiusMetres = 300.0)
    val asked = listOf(TileId.of(level = 3, town.x, town.y))
    val etag = layers.layers(MASTER, asked, null).etag

    val again = layers.layers(MASTER, asked, ifNoneMatch = etag)

    assertEquals(etag, again.etag)
    assertNull(again.tiles)
    verify(exactly = 1) { pois.liveIn(any()) }
  }

  @Test
  fun `the ETag changes with the world, the charts and the tiles asked for`() {
    chart(radiusMetres = 300.0)
    val tile = TileId.of(level = 3, town.x, town.y)
    val etags = mutableListOf(layers.layers(MASTER, listOf(tile), null).etag)

    etags += layers.layers(MASTER, listOf(tile, TileId(3, 0, 0)), null).etag
    worldRevision++
    etags += layers.layers(MASTER, listOf(tile), null).etag
    chart(radiusMetres = 600.0)
    etags += layers.layers(MASTER, listOf(tile), null).etag

    assertEquals(etags.size, etags.distinct().size, "$etags")
  }

  @Test
  fun `a chart elsewhere leaves the ETag as it was`() {
    chart(radiusMetres = 300.0)
    val asked = listOf(TileId.of(level = 1, town.x, town.y))
    val etag = layers.layers(MASTER, asked, null).etag

    coverage = coverage.copy().also { it.fillDisc((town.x + 100_000.0) % generated.config.widthMetres, town.y, 1_000.0) }
    ground.onChartsChanged(ChartsChangedEvent(this, MASTER))

    assertEquals(etag, layers.layers(MASTER, asked, null).etag)
  }

  @Test
  fun `a level the map does not serve is refused`() {
    assertThrows<IllegalArgumentException> { layers.layers(MASTER, listOf(TileId(8, 0, 0)), null) }
  }

  @Test
  fun `a place is found and described only once it is charted`() {
    val name = assertNotNull(town.name)
    assertTrue(layers.find(MASTER, name, limit = 10).isEmpty())
    assertNull(layers.placeDetail(MASTER, town.id))

    chart(radiusMetres = 300.0)

    assertEquals(town.id, layers.find(MASTER, name, limit = 10).first().id)
    assertEquals(listOf(shop), layers.placeDetail(MASTER, town.id)?.services)
    assertNotEquals(town.id.toDouble().toLong(), town.id, "this id would survive as a JSON number")
  }

  private fun placesOn(tile: TileId): List<MapPlace> {
    return layers.layers(MASTER, listOf(tile), null).tiles!!.single().places
  }

  private fun chart(radiusMetres: Double) {
    coverage = coverage.copy().also { it.fillDisc(town.x, town.y, radiusMetres) }
    ground.onChartsChanged(ChartsChangedEvent(this, MASTER))
  }

  private fun chartEverything() {
    coverage = coverage.copy().also { it.fillAll() }
    ground.onChartsChanged(ChartsChangedEvent(this, MASTER))
  }

  private companion object {
    const val MASTER = 7L
  }
}
