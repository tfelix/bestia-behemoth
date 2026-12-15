package net.bestia.zone.world.stream

import net.bestia.worldgen.core.ChunkPos
import org.springframework.stereotype.Component

/**
 * Chunks this node has to send without a request: no manifest of this node offered them, so no client asks
 * for them here. Tick thread, like the rest of the streaming layer.
 */
@Component
class OwedChunks {

  private val owed = HashMap<Long, LinkedHashSet<ChunkPos>>()

  fun owe(accountId: Long, chunk: ChunkPos) {
    owed.getOrPut(accountId) { LinkedHashSet() }.add(chunk)
  }

  fun cancel(accountId: Long, chunk: ChunkPos) {
    val chunks = owed[accountId] ?: return

    chunks.remove(chunk)
    if (chunks.isEmpty()) owed.remove(accountId)
  }

  fun forget(accountId: Long) {
    owed.remove(accountId)
  }

  fun isOwedTo(accountId: Long): Boolean {
    return accountId in owed
  }

  /**
   * Offers every owed chunk to [send], at most [perAccount] sent ones per account and call.
   *
   * @param send false keeps the chunk owed, for a payload that is still being made
   */
  fun serve(perAccount: Int, send: (accountId: Long, chunk: ChunkPos) -> Boolean) {
    val accounts = owed.entries.iterator()
    while (accounts.hasNext()) {
      val (accountId, chunks) = accounts.next()
      var sent = 0

      val waiting = chunks.iterator()
      while (waiting.hasNext() && sent < perAccount) {
        if (!send(accountId, waiting.next())) continue

        waiting.remove()
        sent++
      }

      if (chunks.isEmpty()) accounts.remove()
    }
  }
}
