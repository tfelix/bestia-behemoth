package net.bestia.zone.cartography.tile

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CountDownLatch

class TileBakeTest {

  private val tiles = (0L until 40L).map { TileId(3, it, 0) }

  @Test
  fun `every tile is rendered once, and a kept one is not rendered again`() {
    val kept = tiles.take(10).toSet()
    val rendered = ConcurrentHashMap.newKeySet<TileId>()
    val bake = TileBake(tiles.asSequence(), threads = 3, bake = { it !in kept && rendered.add(it) })

    bake.start()
    bake.await()

    assertEquals(tiles.toSet() - kept, rendered)
    assertEquals(30, bake.rendered)
    assertEquals(10, bake.kept)
    assertTrue(bake.isDone)
  }

  @Test
  fun `a tile that fails is counted and the rest is still rendered`() {
    val broken = tiles[5]
    val failures = ConcurrentHashMap.newKeySet<TileId>()
    val bake = TileBake(
      tiles.asSequence(),
      threads = 2,
      bake = { if (it == broken) throw IllegalStateException("no raster") else true },
      onFailure = { tile, _ -> failures.add(tile) }
    )

    bake.start()
    bake.await()

    assertEquals(setOf(broken), failures)
    assertEquals(1, bake.failed)
    assertEquals(39, bake.rendered)
  }

  @Test
  fun `a stop ends the work after the tile in hand`() {
    val first = CountDownLatch(1)
    val go = CountDownLatch(1)
    val bake = TileBake(tiles.asSequence(), threads = 1, bake = {
      first.countDown()
      go.await()
      true
    })

    bake.start()
    first.await()
    val stopper = Thread { bake.stop() }
    stopper.start()
    // The stop is asked for while the first tile is still in hand, so the flag is up before the tile ends.
    while (stopper.state != Thread.State.WAITING) Thread.onSpinWait()
    go.countDown()
    stopper.join()

    assertEquals(1, bake.rendered)
  }
}
