package net.bestia.zone.cartography.tile

import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import java.util.concurrent.CompletableFuture
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import kotlin.test.assertContentEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class DrawnTilesTest {

  private val pool = TileRenderPool(threads = 2, queueCapacity = 8, rendersPerMaster = 2, timeoutMillis = 5_000)
  private val callers = Executors.newCachedThreadPool()
  private val draws = AtomicInteger()

  @AfterEach
  fun stop() {
    callers.shutdownNow()
    pool.close()
  }

  @Test
  fun `a full cache lets old tiles go and still keeps new ones`() {
    val tiles = DrawnTiles(maxBytes = 100L * TILE_BYTES, pool)
    repeat(1_000) { tiles.get("old-$it", MASTER, ::draw) }

    draws.set(0)
    repeat(10) { tiles.get("new", MASTER, ::draw) }
    assertTrue(draws.get() <= 2, "a new tile was drawn ${draws.get()} times for 10 requests")

    draws.set(0)
    repeat(1_000) { tiles.get("old-$it", MASTER, ::draw) }
    assertTrue(draws.get() > 500, "only ${draws.get()} of 1000 tiles had been let go, with room for 100")
  }

  @Test
  fun `requests for a tile being drawn wait for it, and take no slot of their own`() {
    val tiles = DrawnTiles(maxBytes = 1_000_000, pool)
    val release = CountDownLatch(1)
    val started = CountDownLatch(1)

    val asked = (1..5).map {
      CompletableFuture.supplyAsync({
        tiles.get("tile", MASTER) {
          started.countDown()
          release.await()
          draw()
        }
      }, callers)
    }
    assertTrue(started.await(5, TimeUnit.SECONDS))
    release.countDown()

    for (answer in asked) assertContentEquals(ByteArray(TILE_BYTES), answer.get(5, TimeUnit.SECONDS))
    assertEquals(1, draws.get())
  }

  @Test
  fun `a master may wait for only so many tiles at once`() {
    val tiles = DrawnTiles(maxBytes = 1_000_000, pool, waitsPerMaster = 0)
    val release = CountDownLatch(1)
    val started = CountDownLatch(1)
    val slow = CompletableFuture.supplyAsync({
      tiles.get("tile", MASTER) {
        started.countDown()
        release.await()
        draw()
      }
    }, callers)
    assertTrue(started.await(5, TimeUnit.SECONDS))

    assertThrows<TileRenderPool.Unavailable> { tiles.get("tile", MASTER, ::draw) }
    release.countDown()

    assertNotNull(slow.get(5, TimeUnit.SECONDS))
    assertNotNull(tiles.get("tile", MASTER, ::draw), "a tile already drawn is no waiting")
  }

  @Test
  fun `a refused render reaches only its asker and is tried again`() {
    val tiles = DrawnTiles(maxBytes = 1_000_000, pool)
    val release = CountDownLatch(1)
    val started = CountDownLatch(2)
    repeat(2) { n ->
      callers.submit {
        tiles.get("slow-$n", MASTER) {
          started.countDown()
          release.await()
          draw()
        }
      }
    }
    assertTrue(started.await(5, TimeUnit.SECONDS))

    assertThrows<TileRenderPool.Unavailable> { tiles.get("tile", MASTER, ::draw) }
    assertThrows<TileRenderPool.Unavailable> { tiles.get("tile", MASTER, ::draw) }
    release.countDown()

    assertNotNull(tiles.get("tile", OTHER_MASTER, ::draw))
  }

  @Test
  fun `a failed render and a tile with nothing to show are not kept`() {
    val tiles = DrawnTiles(maxBytes = 1_000_000, pool)

    assertThrows<IllegalStateException> { tiles.get("tile", MASTER) { error("no ink") } }
    assertNull(tiles.get("tile", MASTER) { null })
    assertNotNull(tiles.get("tile", MASTER, ::draw))
  }

  private fun draw(): ByteArray {
    draws.incrementAndGet()
    return ByteArray(TILE_BYTES)
  }

  private companion object {
    const val MASTER = 1L
    const val OTHER_MASTER = 2L
    const val TILE_BYTES = 100
  }
}
