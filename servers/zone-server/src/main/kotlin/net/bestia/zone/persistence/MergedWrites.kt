package net.bestia.zone.persistence

import java.util.concurrent.ConcurrentHashMap

/**
 * Writes about one thing at a time, for what changes with every hit. While a write waits for its turn, later ones
 * about the same [K] are merged into it, so a slow database gets fewer writes instead of a longer queue.
 *
 * @param merge what to write in place of the waiting value and the one that came after it
 */
class MergedWrites<K : Any, V : Any>(
  private val jobs: AsyncJobExecutor,
  private val merge: (waiting: V, later: V) -> V,
) {
  private val waiting = ConcurrentHashMap<K, V>()

  /** @param orderKey as in [AsyncJobExecutor.submit]; the same for every write about [key] */
  fun enqueue(orderKey: Any, key: K, value: V, write: (V) -> Unit) {
    var isFirst = false
    waiting.compute(key) { _, before ->
      isFirst = before == null
      if (before == null) value else merge(before, value)
    }
    if (!isFirst) return

    // Kept outside the job, because the executor may run it again.
    var taken: V? = null
    jobs.submit(orderKey) {
      val due = taken ?: waiting.remove(key) ?: return@submit
      taken = due
      write(due)
    }
  }
}
