package net.bestia.zone.blackboard

import net.bestia.bnet.proto.OperationErrorProto.OpError
import net.bestia.zone.blackboard.persistence.BlackboardPosting
import net.bestia.zone.blackboard.persistence.BlackboardPostingRepository
import net.bestia.zone.ecs.core.WorldView
import net.bestia.zone.economy.CommodityItems
import net.bestia.zone.economy.WorldReserve
import net.bestia.zone.entity.GameMetrics.CoinSource
import net.bestia.zone.identity.MasterEntityResolver
import net.bestia.zone.item.container.InventoryService
import net.bestia.zone.item.container.ReservedItem
import net.bestia.zone.item.ecs.grantToLive
import net.bestia.zone.item.ecs.takeFromLive
import net.bestia.zone.item.persistence.ItemRepository
import net.bestia.zone.persistence.afterCommit
import net.bestia.zone.postal.parcel.ParcelService
import net.bestia.zone.quest.QuestDraft
import net.bestia.zone.quest.QuestService
import org.springframework.data.repository.findByIdOrNull
import org.springframework.stereotype.Component
import org.springframework.transaction.support.TransactionTemplate

/**
 * How coins move in and out of a board's keeping: taken from a bag when something is posted or pledged, and paid
 * into a bag or sent by post when it is settled. The database moves first; a live bag follows after the commit.
 */
@Component
class BoardEscrow(
  private val quests: QuestService,
  private val postings: BlackboardPostingRepository,
  private val inventoryService: InventoryService,
  private val commodityItems: CommodityItems,
  private val itemRepository: ItemRepository,
  private val parcels: ParcelService,
  private val reserve: WorldReserve,
  private val masters: MasterEntityResolver,
  private val world: WorldView,
  private val transactions: TransactionTemplate,
) {

  /**
   * Takes [pay] and [fee] from the poster's bag and opens the quest with the posting [postingOf] builds. A null
   * posting undoes it all, for goods that could not be taken along.
   *
   * @return the refusal, or null once the quest is on the boards
   */
  fun post(visit: BoardVisit, pay: Long, fee: Long, draft: QuestDraft, postingOf: (questId: Long) -> BlackboardPosting?): OpError? {
    val coinId = commodityItems.coinItemId() ?: return OpError.REQUEST_REFUSED
    val refusal = transactions.execute { status ->
      if (!inventoryService.consumeAll(visit.masterId, listOf(coinId to (pay + fee).toInt()))) {
        status.setRollbackOnly()
        return@execute OpError.BLACKBOARD_CANNOT_AFFORD
      }
      val quest = quests.create(draft)
      val posting = postingOf(quest.id)
      if (posting == null) {
        status.setRollbackOnly()
        return@execute OpError.REQUEST_REFUSED
      }
      postings.save(posting)
      null
    }
    if (refusal != null) {
      return refusal
    }

    world.takeFromLive(visit.masterEntityId, ReservedItem.stack(coinId, (pay + fee).toInt(), weight = 0))
    world.read { reserve.charge(-fee.toDouble(), CoinSource.QUEST_FEE) }

    return null
  }

  /** Takes [coins] from [masterId]'s bag inside the caller's transaction. @return false when it holds too few */
  fun takeFromBag(masterId: Long, coins: Long): Boolean {
    if (coins <= 0) {
      return true
    }
    val coinId = commodityItems.coinItemId() ?: return false
    if (!inventoryService.consumeAll(masterId, listOf(coinId to coins.toInt()))) {
      return false
    }
    afterCommit { masters.playedMasterEntityOf(masterId)?.let { world.takeFromLive(it, ReservedItem.stack(coinId, coins.toInt(), weight = 0)) } }

    return true
  }

  /** Pays [coins] into [masterId]'s bag inside the caller's transaction, and into the live bag after it. */
  fun payIntoBag(masterId: Long, coins: Long) {
    val coinId = commodityItems.coinItemId() ?: return
    if (coins <= 0) {
      return
    }
    inventoryService.grantToMaster(masterId, coinId, coins.toInt())
    afterCommit { masters.playedMasterEntityOf(masterId)?.let { world.grantToLive(it, listOf(ReservedItem.stack(coinId, coins.toInt(), weight = 0))) } }
  }

  /** Sends [coins] to [masterId]'s mailbox at once, inside the caller's transaction. */
  fun mail(masterId: Long, coins: Long) {
    if (coins <= 0) {
      return
    }
    val coin = commodityItems.coinItemId()?.let { itemRepository.findByIdOrNull(it) } ?: return
    parcels.postInstant(masterId, SENDER_NAME) { it.addStackable(coin, coins.toInt()) }
  }

  companion object {
    const val SENDER_NAME = "Blackboard"
  }
}
