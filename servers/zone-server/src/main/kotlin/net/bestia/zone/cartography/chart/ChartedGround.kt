package net.bestia.zone.cartography.chart

import com.github.benmanes.caffeine.cache.AsyncCache
import com.github.benmanes.caffeine.cache.Caffeine
import net.bestia.zone.cartography.coverage.Coverage
import org.springframework.stereotype.Service
import org.springframework.transaction.event.TransactionPhase
import org.springframework.transaction.event.TransactionalEventListener
import java.time.Duration
import java.util.concurrent.CompletableFuture

/**
 * What each master has charted, for the map requests, which come by the dozen when a map opens.
 *
 * A [ChartsChangedEvent] drops the entry at once: the client remembers a 404 for uncharted ground until its charts
 * change, so an answer from before a survey would stay on its map as fog. Kept only briefly besides, because the event
 * reaches this node alone and the next map request may be another's.
 */
@Service
class ChartedGround(private val charts: ChartService) {

  private val byMaster: AsyncCache<Long, Coverage> = Caffeine.newBuilder()
    .expireAfterWrite(TIME_TO_LIVE)
    .maximumSize(MAX_MASTERS)
    .buildAsync()

  /** Shared between requests, so read it and never write to it. Waits for a load that is already running. */
  fun of(masterId: Long): Coverage {
    val load = CompletableFuture<Coverage>()
    val earlier = byMaster.asMap().putIfAbsent(masterId, load)
    if (earlier != null) return earlier.join()

    try {
      return charts.inventoryCoverage(masterId).also { load.complete(it) }
    } catch (e: Throwable) {
      load.completeExceptionally(e)
      throw e
    }
  }

  /**
   * After the commit, so the next load reads the new charts. Taking out a load that still runs also keeps its
   * result from being stored.
   */
  @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, fallbackExecution = true)
  fun onChartsChanged(event: ChartsChangedEvent) {
    byMaster.asMap().remove(event.masterId)
  }

  private companion object {
    val TIME_TO_LIVE: Duration = Duration.ofSeconds(2)
    const val MAX_MASTERS = 500L
  }
}
