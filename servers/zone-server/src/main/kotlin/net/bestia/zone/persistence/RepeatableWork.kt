package net.bestia.zone.persistence

import net.bestia.zone.ecs.core.WorldChanges

/**
 * Runs work again that lost a lock race or found no connection, but only while it has neither committed nor changed
 * the world: what it already did would be done twice.
 */
class RepeatableWork(private val commits: CommitCounter) {

  /** @param beforeEach asked before every run; false gives the work up */
  fun run(beforeEach: () -> Boolean = { true }, onRetry: (Exception) -> Unit, work: () -> Unit) {
    val untouched = effectsOfThisThread()
    var attempt = 1

    while (beforeEach()) {
      try {
        work()
        return
      } catch (e: Exception) {
        if (!e.isTransientDbFailure() || attempt >= ATTEMPTS || effectsOfThisThread() != untouched) throw e

        onRetry(e)
        Thread.sleep(RETRY_PAUSE_MILLIS * attempt)
        attempt++
      }
    }
  }

  private fun effectsOfThisThread(): Long {
    return commits.ofThisThread() + WorldChanges.ofThisThread()
  }

  private companion object {
    const val ATTEMPTS = 3
    const val RETRY_PAUSE_MILLIS = 50L
  }
}
