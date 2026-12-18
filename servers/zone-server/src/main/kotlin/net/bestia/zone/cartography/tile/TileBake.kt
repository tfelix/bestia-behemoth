package net.bestia.zone.cartography.tile

import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

/**
 * Renders a list of tiles on a few threads of its own, until it is done or told to stop.
 *
 * Slow on purpose: the threads run at the lowest priority, because the zone is serving players while this works
 * and a tile nobody has asked for can wait. A tile that fails is counted and skipped, so one bad tile does not
 * end the work; it is rendered again when a player asks for it.
 *
 * @param bake renders one tile unless it is already kept. True when it rendered.
 */
class TileBake(
  tiles: Sequence<TileId>,
  private val threads: Int,
  private val bake: (TileId) -> Boolean,
  private val onFailure: (TileId, Exception) -> Unit = { _, _ -> },
) {

  private val remaining = tiles.iterator()
  private val stopped = AtomicBoolean()
  private val workers = ArrayList<Thread>()

  private val renderedCount = AtomicLong()
  private val keptCount = AtomicLong()
  private val failedCount = AtomicLong()

  /** Tiles rendered by this run, tiles found already kept, and tiles that could not be rendered. */
  val rendered: Long get() = renderedCount.get()
  val kept: Long get() = keptCount.get()
  val failed: Long get() = failedCount.get()

  val isDone: Boolean get() = workers.none { it.isAlive }

  fun start() {
    repeat(threads) { index ->
      val worker = Thread(::work, "map-prerender-$index")
      worker.isDaemon = true
      worker.priority = Thread.MIN_PRIORITY
      workers.add(worker)
      worker.start()
    }
  }

  /** Stops after the tiles now being rendered. Waits for them, so nothing is half written at shutdown. */
  fun stop() {
    stopped.set(true)
    workers.forEach { it.join() }
  }

  fun await() {
    workers.forEach { it.join() }
  }

  private fun work() {
    while (!stopped.get()) {
      val tile = next() ?: return
      try {
        if (bake(tile)) renderedCount.incrementAndGet() else keptCount.incrementAndGet()
      } catch (e: Exception) {
        failedCount.incrementAndGet()
        onFailure(tile, e)
      }
    }
  }

  private fun next(): TileId? {
    synchronized(remaining) {
      return if (remaining.hasNext()) remaining.next() else null
    }
  }
}
