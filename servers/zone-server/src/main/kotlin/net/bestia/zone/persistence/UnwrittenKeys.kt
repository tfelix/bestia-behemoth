package net.bestia.zone.persistence

import java.util.concurrent.ConcurrentHashMap

/**
 * What a journal could not write, so its next flush writes it again. Filled by the DB workers, drained by whoever
 * flushes.
 */
class UnwrittenKeys<K : Any> {
  private val keys = ConcurrentHashMap.newKeySet<K>()

  /** Runs [write], which saves [written]. They are remembered when it throws, until a later write succeeds. */
  fun rememberOnFailure(written: Collection<K>, write: () -> Unit) {
    try {
      write()
    } catch (e: Exception) {
      keys.addAll(written)
      throw e
    }
    keys.removeAll(written.toSet())
  }

  fun drain(): List<K> {
    return keys.filter(keys::remove)
  }
}
