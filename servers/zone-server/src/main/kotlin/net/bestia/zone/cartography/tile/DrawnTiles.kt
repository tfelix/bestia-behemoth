package net.bestia.zone.cartography.tile

import com.github.benmanes.caffeine.cache.AsyncCache
import com.github.benmanes.caffeine.cache.Caffeine
import java.util.concurrent.CompletableFuture
import java.util.concurrent.CompletionException
import java.util.concurrent.ConcurrentHashMap

/**
 * Drawn tiles by ETag, up to [maxBytes] of them. Requests for a tile that is being drawn wait for that one render,
 * at most [waitsPerMaster] of one master's: each holds one of the bus's requests in flight while it waits.
 */
class DrawnTiles(
  maxBytes: Long,
  private val pool: TileRenderPool,
  private val waitsPerMaster: Int = WAITS_PER_MASTER,
) {

  private val tiles: AsyncCache<String, ByteArray?> = Caffeine.newBuilder()
    .maximumWeight(maxBytes)
    .weigher<String, ByteArray> { _, bytes -> bytes.size }
    .buildAsync()

  private val waiting = ConcurrentHashMap<Long, Int>()

  /**
   * The tile, drawn on the pool as a render of [masterId] unless it is held. Null when [draw] finds nothing to
   * show. Only a drawn tile is kept: after a refused or failed render the next request tries again.
   *
   * @throws TileRenderPool.Unavailable when the pool cannot draw it now
   */
  fun get(etag: String, masterId: Long, draw: () -> ByteArray?): ByteArray? {
    var isOwnRender = false
    val tile: CompletableFuture<ByteArray?> = tiles.get(etag) { _, _ ->
      isOwnRender = true
      pool.render(masterId, draw)
    }
    if (isOwnRender || tile.isDone) return resultOf(tile)

    if (waiting.merge(masterId, 1, Int::plus)!! > waitsPerMaster) {
      stopWaiting(masterId)
      throw TileRenderPool.Unavailable("Master $masterId already waits for $waitsPerMaster tiles being drawn")
    }
    try {
      return resultOf(tile)
    } finally {
      stopWaiting(masterId)
    }
  }

  private fun stopWaiting(masterId: Long) {
    waiting.computeIfPresent(masterId) { _, count -> if (count == 1) null else count - 1 }
  }

  private fun resultOf(tile: CompletableFuture<ByteArray?>): ByteArray? {
    try {
      return tile.join()
    } catch (e: CompletionException) {
      throw e.cause ?: e
    }
  }

  private companion object {
    /** Room for the game and the web client opening the same map at once, and well under the bus's requests in flight. */
    const val WAITS_PER_MASTER = 24
  }
}
