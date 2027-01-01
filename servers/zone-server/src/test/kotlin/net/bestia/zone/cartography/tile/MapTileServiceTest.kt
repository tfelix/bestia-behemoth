package net.bestia.zone.cartography.tile

import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkConstructor
import io.mockk.unmockkConstructor
import io.mockk.verify
import net.bestia.worldgen.core.WorldWrap
import net.bestia.zone.bestia.persistence.Bestia
import net.bestia.zone.cartography.CartographyConfig
import net.bestia.zone.cartography.chart.ChartService
import net.bestia.zone.cartography.chart.ChartedGround
import net.bestia.zone.cartography.coverage.Coverage
import net.bestia.zone.cartography.coverage.SurveyGrid
import net.bestia.zone.spawn.ecs.WildSpawnerService
import net.bestia.zone.world.GeneratedWorlds
import net.bestia.zone.world.ReadsLargeWorlds
import net.bestia.zone.world.WorldService
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File
import java.util.concurrent.CompletableFuture
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** When a tile is drawn, and when it is not. What is on it and who may see it is `MapQueriesTest`'s. */
@ReadsLargeWorlds
class MapTileServiceTest {

  @TempDir
  lateinit var directory: File

  private val generated = GeneratedWorlds.of(42L)
  private val worldService = mockk<WorldService> {
    every { generated } returns this@MapTileServiceTest.generated
    every { config } returns this@MapTileServiceTest.generated.config
  }
  private val coverages = HashMap<Long, Coverage>()
  private val charts = mockk<ChartService> {
    every { inventoryCoverage(any()) } answers { coverages.getValue(firstArg()) }
  }
  private val services = ArrayList<MapTileService>()
  private val callers = Executors.newCachedThreadPool()

  private val tile = TileId.of(level = 3, CENTRE, CENTRE)

  @BeforeEach
  fun slowDownDrawing() {
    mockkConstructor(TileRenderer::class)
    every { anyConstructed<TileRenderer>().draw(any()) } answers {
      Thread.sleep(200)
      callOriginal()
    }

    chart(WHOLE, radiusMetres = 10_000.0)
    chart(PARTLY, radiusMetres = 700.0)
    chart(PARTLY_TOO, radiusMetres = 900.0)
  }

  @AfterEach
  fun stop() {
    unmockkConstructor(TileRenderer::class)
    services.forEach { it.shutdown() }
    callers.shutdownNow()
  }

  @Test
  fun `an asker whose copy is current is told so without anything being drawn`() {
    val species = mockk<Bestia> {
      every { id } returns 1L
      every { habitat } returns ""
    }
    val before = service("before")
    val whole = before.tile(WHOLE, tile)!!.etag
    val partly = before.tile(PARTLY, tile)!!.etag
    val habitat = before.habitat(PARTLY, species, tile)!!.etag
    verifyDraws(1)

    // Over an empty directory and with nothing in memory, so all it can go by is the charts.
    val after = service("after")
    val answers = listOf(
      after.tile(WHOLE, tile, ifNoneMatch = whole),
      after.tile(PARTLY, tile, ifNoneMatch = partly),
      after.habitat(PARTLY, species, tile, ifNoneMatch = habitat),
    )

    assertEquals(listOf(whole, partly, habitat), answers.map { it?.etag })
    assertTrue(answers.all { it != null && it.bytes == null })
    verifyDraws(1)
    assertNotNull(after.tile(PARTLY, tile, ifNoneMatch = whole)?.bytes, "another tile's ETag is no current copy")
  }

  @Test
  fun `a cold tile many ask for at once is drawn once, whatever each may see of it`() {
    val service = service("cold")

    val answers = atOnce(listOf(WHOLE, WHOLE, PARTLY, PARTLY, PARTLY_TOO, PARTLY_TOO)) { service.tile(it, tile) }

    assertTrue(answers.all { it?.bytes != null })
    assertEquals(3, answers.map { it!!.etag }.distinct().size)
    verifyDraws(1)
  }

  @Test
  fun `more askers than one master may have renders are all answered from one render`() {
    val service = service("crowd")

    val answers = atOnce(List(20) { PARTLY }) { service.tile(it, tile) }

    assertTrue(answers.all { it?.bytes != null })
    verifyDraws(1)
  }

  @Test
  fun `no more tiles are drawn at once than the config allows`() {
    val drawing = AtomicInteger()
    val most = AtomicInteger()
    every { anyConstructed<TileRenderer>().draw(any()) } answers {
      most.accumulateAndGet(drawing.incrementAndGet(), ::maxOf)
      Thread.sleep(50)
      callOriginal().also { drawing.decrementAndGet() }
    }
    val service = service("bounded", renderThreads = 1)

    val answers = atOnce(listOf(0L, 1L, 2L, 3L)) { service.tile(WHOLE, tile.copy(tx = tile.tx + it)) }

    assertTrue(answers.all { it?.bytes != null })
    verifyDraws(4)
    assertEquals(1, most.get())
  }

  @Test
  fun `uncharted ground is never drawn`() {
    val elsewhere = TileId.of(level = 3, CENTRE + 60_000.0, CENTRE)

    assertNull(service("fog").tile(WHOLE, elsewhere))
    verifyDraws(0)
  }

  private fun chart(masterId: Long, radiusMetres: Double) {
    val coverage = Coverage(SurveyGrid(WorldWrap(generated.config)))
    coverage.fillDisc(CENTRE, CENTRE, radiusMetres)
    coverages[masterId] = coverage
  }

  private fun service(name: String, renderThreads: Int = 2): MapTileService {
    val config = CartographyConfig(
      1_000.0,
      cacheDir = File(directory, name).path,
      levels = (0..7).toList(),
      renderThreads = renderThreads,
    )
    val spawner = mockk<WildSpawnerService> { every { dens } returns emptyList() }

    return MapTileService(worldService, ChartedGround(charts), config, spawner).also { services += it }
  }

  private fun <T> atOnce(masterIds: List<Long>, ask: (Long) -> T): List<T> {
    val ready = CountDownLatch(masterIds.size)
    return masterIds
      .map { masterId ->
        CompletableFuture.supplyAsync({
          ready.countDown()
          ready.await()
          ask(masterId)
        }, callers)
      }
      .map { it.get(30, TimeUnit.SECONDS) }
  }

  private fun verifyDraws(times: Int) {
    verify(exactly = times) { anyConstructed<TileRenderer>().draw(any()) }
  }

  private companion object {
    const val WHOLE = 1L
    const val PARTLY = 2L
    const val PARTLY_TOO = 3L

    /** The middle of the world, far from its seams. */
    const val CENTRE = 128_000.0
  }
}
