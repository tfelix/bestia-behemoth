package net.bestia.zone.trade

import net.bestia.zone.util.AccountId
import net.bestia.zone.util.EntityId

/** What a player does in a trade, in a form that travels to the node that hosts the trade. */
sealed interface TradeCommand {
  val accountId: AccountId
  val tradeId: Long

  fun runOn(trades: TradeService)

  data class Answer(override val accountId: AccountId, override val tradeId: Long, val accept: Boolean) : TradeCommand {
    override fun runOn(trades: TradeService) {
      trades.answerRequest(accountId, tradeId, accept)
    }
  }

  data class OfferItem(
    override val accountId: AccountId,
    override val tradeId: Long,
    val playerItemId: Long,
    val amount: Int,
  ) : TradeCommand {
    override fun runOn(trades: TradeService) {
      trades.offerItem(accountId, tradeId, playerItemId, amount)
    }
  }

  data class RetractItem(override val accountId: AccountId, override val tradeId: Long, val offerSlotId: Long) : TradeCommand {
    override fun runOn(trades: TradeService) {
      trades.retractItem(accountId, tradeId, offerSlotId)
    }
  }

  data class OfferBestia(
    override val accountId: AccountId,
    override val tradeId: Long,
    val entityId: EntityId,
    val acceptCarriedItems: Boolean,
  ) : TradeCommand {
    override fun runOn(trades: TradeService) {
      trades.offerBestia(accountId, tradeId, entityId, acceptCarriedItems)
    }
  }

  data class Lock(override val accountId: AccountId, override val tradeId: Long, val locked: Boolean) : TradeCommand {
    override fun runOn(trades: TradeService) {
      trades.setLock(accountId, tradeId, locked)
    }
  }

  data class Confirm(override val accountId: AccountId, override val tradeId: Long) : TradeCommand {
    override fun runOn(trades: TradeService) {
      trades.confirm(accountId, tradeId)
    }
  }

  data class Cancel(override val accountId: AccountId, override val tradeId: Long) : TradeCommand {
    override fun runOn(trades: TradeService) {
      trades.cancel(accountId, tradeId)
    }
  }
}
