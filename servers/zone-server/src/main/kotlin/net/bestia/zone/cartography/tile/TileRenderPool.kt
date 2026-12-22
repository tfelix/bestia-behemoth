package net.bestia.zone.cartography.tile

import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.CompletableFuture
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException
import java.util.concurrent.atomic.AtomicInteger

/**
 * Renders tiles on a few threads of their own, with a bounded queue and a cap on the renders of each master.
 *
 * Every tile request waits until its render is done. Without bounds, one client asking faster than tiles render
 * would grow the queue without end and use up the bus's requests in flight, and the map would stop for everyone.
 * A full queue or a master at its cap is refused at once instead, and the client asks again later.
 */
class TileRenderPool(
  threads: Int,
  queueCapacity: Int,
  private val rendersPerMaster: Int,
  private val timeoutMillis: Long
) : AutoCloseable {

  /**
   * The pool cannot render this tile now: it is full, or the render took too long.
   *
   * Its own type, so the controller can answer "come back later". A tile refused as 500 is one the client has no
   * reason to ask for again, and a cold zoom level that fails once then stays fog for the whole session.
   */
  class Unavailable(message: String, cause: Throwable? = null) : RuntimeException(message, cause)

  private val workers = ThreadPoolExecutor(
    threads,
    threads,
    0L,
    TimeUnit.MILLISECONDS,
    ArrayBlockingQueue(queueCapacity)
  ) { runnable ->
    Thread(runnable, "map-render").apply { isDaemon = true }
  }

  /** Counted from admission until the request is answered, so a render that timed out still frees its slot. */
  private val rendersInFlight = ConcurrentHashMap<Long, AtomicInteger>()

  internal val queuedRenders: Int get() = workers.queue.size

  /**
   * The result of [work], which fails with [Unavailable] when it takes too long.
   *
   * @throws Unavailable at once when the queue is full or [masterId] is at its cap
   */
  fun <T> render(masterId: Long, work: () -> T): CompletableFuture<T> {
    val inFlight = rendersInFlight.computeIfAbsent(masterId) { AtomicInteger() }
    if (inFlight.incrementAndGet() > rendersPerMaster) {
      inFlight.decrementAndGet()
      throw Unavailable("Master $masterId already has $rendersPerMaster renders in flight")
    }

    val rendered = CompletableFuture<T>()
    val task = try {
      workers.submit {
        try {
          rendered.complete(work())
        } catch (e: Throwable) {
          rendered.completeExceptionally(e)
        }
      }
    } catch (e: RejectedExecutionException) {
      inFlight.decrementAndGet()
      throw Unavailable("The render queue is full", e)
    }

    return rendered.orTimeout(timeoutMillis, TimeUnit.MILLISECONDS).handle { result, failure ->
      inFlight.decrementAndGet()
      if (failure is TimeoutException) {
        task.cancel(true)
        throw Unavailable("Rendering a tile took longer than $timeoutMillis ms", failure)
      }
      if (failure != null) throw failure
      result
    }
  }

  override fun close() {
    workers.shutdownNow()
  }
}
