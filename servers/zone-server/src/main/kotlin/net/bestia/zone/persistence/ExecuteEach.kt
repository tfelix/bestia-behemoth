package net.bestia.zone.persistence

import io.github.oshai.kotlinlogging.KotlinLogging
import org.springframework.transaction.support.TransactionTemplate

private val LOG = KotlinLogging.logger { }

/**
 * Runs [block] for each of [rows] in a transaction of its own, for a sweep over what is due. A row that fails is
 * logged and left for the next sweep, so it does not hold up the others.
 *
 * @return what the committed ones answered
 */
fun <K, R : Any> TransactionTemplate.executeEach(rows: Iterable<K>, block: (K) -> R?): List<R> {
  return rows.mapNotNull { row ->
    try {
      execute { block(row) }
    } catch (e: Exception) {
      LOG.error(e) { "Settling $row failed, the next sweep tries again" }
      null
    }
  }
}
