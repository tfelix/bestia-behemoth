package net.bestia.login.zone

import io.github.oshai.kotlinlogging.KotlinLogging
import net.bestia.bus.contract.KickOrder
import net.bestia.bus.valkey.ValkeyStreamAppender
import net.bestia.login.account.AccountSessionsTerminatedEvent
import net.bestia.login.metrics.LoginMetrics
import org.springframework.scheduling.annotation.Scheduled
import org.springframework.stereotype.Component
import org.springframework.transaction.event.TransactionPhase
import org.springframework.transaction.event.TransactionalEventListener
import java.util.concurrent.ConcurrentLinkedQueue

/**
 * Kicks an account from the zones once its sessions are ended, by appending a kick order to the stream every
 * zone node reads. After the commit: a kick the database then rolls back would leave the player kicked with
 * their tokens still valid, free to log straight back in.
 *
 * An order Valkey cannot take now is kept in memory and sent once it can. Until then the player keeps playing, but
 * cannot log in again, because their tokens are already gone.
 */
@Component
class ZoneKickListener(
  private val kickOrders: ValkeyStreamAppender<KickOrder>,
  private val metrics: LoginMetrics = LoginMetrics()
) {

  /** Oldest first. */
  private val unsent = ConcurrentLinkedQueue<KickOrder>()

  @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
  fun onSessionsTerminated(event: AccountSessionsTerminatedEvent) {
    // Stamped here, after the commit, so it is later than every token issued before the sessions were ended.
    val order = KickOrder(event.accountId, event.reason.name, System.currentTimeMillis())

    val startedAt = System.nanoTime()

    try {
      kickOrders.append(order)
      metrics.kickPublished(event.reason, succeeded = true, elapsedNanos = System.nanoTime() - startedAt)
    } catch (e: Exception) {
      metrics.kickPublished(event.reason, succeeded = false, elapsedNanos = System.nanoTime() - startedAt)
      LOG.error(e) { "Could not tell the zones to kick account ${event.accountId} (${event.reason}); trying again" }
      unsent.add(order)
    }
  }

  /** A late order may also end a play begun since. That player still has valid tokens and just comes back. */
  @Scheduled(fixedDelayString = "PT5S")
  fun sendAgain() {
    while (true) {
      val order = unsent.peek() ?: return
      try {
        kickOrders.append(order)
      } catch (e: Exception) {
        LOG.warn { "${unsent.size} kick(s) still wait for Valkey: ${e.message}" }
        return
      }
      unsent.remove(order)
    }
  }

  private companion object {
    private val LOG = KotlinLogging.logger { }
  }
}
