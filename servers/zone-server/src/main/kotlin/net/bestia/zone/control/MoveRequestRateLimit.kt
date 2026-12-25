package net.bestia.zone.control

import net.bestia.zone.session.AccountLeftNodeEvent
import net.bestia.zone.session.AccountDisconnectedEvent
import net.bestia.zone.config.WorldRulesConfig
import net.bestia.zone.util.AccountBudgets
import org.springframework.context.event.EventListener
import org.springframework.stereotype.Component
import org.springframework.core.annotation.Order

/**
 * How often one account may ask to move.
 *
 * A move request costs the client one packet and the server a good deal more: the path is validated on the
 * connection's I/O thread while it holds the world lock, and every accepted one broadcasts a path to
 * everybody in range. Click-to-move produces a few a second at most, so the ceiling is far above what a
 * person can do and far below what spamming it would cost everyone nearby.
 *
 * One limiter for one message is the narrow version of this. The general one belongs in the socket layer,
 * where it would cover every unbounded CMSG rather than only the one that happens to broadcast.
 */
@Component
class MoveRequestRateLimit(config: WorldRulesConfig) {

  private val budgets = AccountBudgets(config.moveRequestsPerSecond, config.moveRequestBurst)

  /** @return false when the account is over its rate, in which case the request belongs in the bin */
  fun spend(accountId: Long): Boolean {
    return budgets.spend(accountId)
  }

  /** Kept on this node only, so it ends as it does for an account that went away. */
  @EventListener
  fun handleAccountLeftNode(event: AccountLeftNodeEvent) {
    handleAccountDisconnected(AccountDisconnectedEvent(this, event.accountId))
  }

  @EventListener
  @Order(AccountDisconnectedEvent.ListenerOrder.MOVE_RATE_LIMIT)
  fun handleAccountDisconnected(event: AccountDisconnectedEvent) {
    budgets.forget(event.accountId)
  }
}
