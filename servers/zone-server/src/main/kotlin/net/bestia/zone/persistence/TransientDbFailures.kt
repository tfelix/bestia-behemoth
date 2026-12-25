package net.bestia.zone.persistence

import org.springframework.dao.ConcurrencyFailureException
import org.springframework.dao.QueryTimeoutException
import org.springframework.transaction.CannotCreateTransactionException

/**
 * Runs a write of its own transaction again when it lost a lock race or could not start, for a job that has to know
 * whether it failed for good. Any other job just throws and [AsyncJobExecutor] runs it again.
 */
fun <T> retryingTransientFailures(attempts: Int = 3, block: () -> T): T {
  var attempt = 1

  while (true) {
    try {
      return block()
    } catch (e: Exception) {
      if (!e.isTransientDbFailure() || attempt >= attempts) throw e

      Thread.sleep(BACKOFF_MILLIS * attempt)
      attempt++
    }
  }
}

/**
 * Another write was faster - a deadlock, or a row that was gone already - or the transaction could not start. Each
 * rolls its transaction back, so a second try may work.
 */
internal fun Exception.isTransientDbFailure(): Boolean {
  return this is ConcurrencyFailureException || this is QueryTimeoutException ||
    this is CannotCreateTransactionException
}

private const val BACKOFF_MILLIS = 50L
