package net.bestia.zone.trade

import net.bestia.zone.util.AccountId
import net.bestia.zone.util.EntityId

/** Asks the node of [accountId] to tie the account to a trade another node hosts. */
data class TradeClaim(
  val tradeId: Long,
  val accountId: AccountId,
  /** The entity the requester clicked. It must be the master the account plays. */
  val entityId: EntityId,
) {

  /** The asked player as the hosting node needs it, or [masterId] 0 when the player is not free to trade. */
  data class Answer(
    val masterId: Long,
    val masterName: String,
  ) {
    val isTaken: Boolean
      get() {
        return masterId != 0L
      }

    companion object {
      val REFUSED = Answer(0L, "")
    }
  }
}
