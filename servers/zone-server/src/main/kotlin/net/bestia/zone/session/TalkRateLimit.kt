package net.bestia.zone.session

import net.bestia.protocol.OperationErrorProto.OpError
import net.bestia.zone.config.WorldRulesConfig
import net.bestia.zone.message.OperationErrorSMSG
import net.bestia.zone.message.OutMessageProcessor
import net.bestia.zone.util.AccountBudgets
import net.bestia.zone.util.AccountId
import org.springframework.context.event.EventListener
import org.springframework.core.annotation.Order
import org.springframework.stereotype.Component

/**
 * How often one account may put something on other players' screens: chat lines, and invitations to a party or a
 * guild. One budget for all of it, so a flood cannot move from one to the other.
 */
@Component
class TalkRateLimit(
  config: WorldRulesConfig,
  private val outMessageProcessor: OutMessageProcessor,
) {

  private val budgets = AccountBudgets(config.talkPerSecond, config.talkBurst)

  /** Tells the player when it refuses, since nothing else shows them that their line went nowhere. */
  fun refuses(accountId: AccountId): Boolean {
    if (budgets.spend(accountId)) {
      return false
    }

    outMessageProcessor.sendToPlayer(accountId, OperationErrorSMSG(OpError.TALKING_TOO_FAST))

    return true
  }

  @EventListener
  fun handleAccountLeftNode(event: AccountLeftNodeEvent) {
    budgets.forget(event.accountId)
  }

  @EventListener
  @Order(AccountDisconnectedEvent.ListenerOrder.TALK_RATE_LIMIT)
  fun handleAccountDisconnected(event: AccountDisconnectedEvent) {
    budgets.forget(event.accountId)
  }
}
