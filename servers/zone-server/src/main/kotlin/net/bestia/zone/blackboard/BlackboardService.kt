package net.bestia.zone.blackboard

import io.github.oshai.kotlinlogging.KotlinLogging
import net.bestia.protocol.OperationErrorProto.OpError
import net.bestia.zone.blackboard.bodyguard.BodyguardCommissions
import net.bestia.zone.blackboard.bounty.BountyCommissions
import net.bestia.zone.blackboard.persistence.BlackboardPosting
import net.bestia.zone.blackboard.persistence.BlackboardPostingRepository
import net.bestia.zone.blackboard.transport.TransportCommissions
import net.bestia.zone.cluster.JobLeases
import net.bestia.zone.ecs.core.WorldView
import net.bestia.zone.economy.CommodityItems
import net.bestia.zone.item.container.InventoryService
import net.bestia.zone.item.container.ReservedItem
import net.bestia.zone.item.ecs.Inventory
import net.bestia.zone.item.ecs.ItemTemplateRegistry
import net.bestia.zone.item.ecs.LiveInventoryMirror
import net.bestia.zone.message.OperationErrorSMSG
import net.bestia.zone.message.OutMessageProcessor
import net.bestia.zone.persistence.executeEach
import net.bestia.zone.postal.office.PostOffices
import net.bestia.zone.postal.parcel.ParcelService
import net.bestia.zone.quest.ObjectiveKind
import net.bestia.zone.quest.ObjectiveScope
import net.bestia.zone.quest.QuestDraft
import net.bestia.zone.quest.QuestObjective
import net.bestia.zone.quest.QuestOrigin
import net.bestia.zone.quest.QuestReward
import net.bestia.zone.quest.QuestService
import net.bestia.zone.quest.QuestStatus
import net.bestia.zone.quest.QuestView
import net.bestia.zone.quest.QuestsDeletedEvent
import net.bestia.zone.text.TextArg
import net.bestia.zone.text.TextRef
import org.springframework.context.event.EventListener
import org.springframework.scheduling.annotation.Scheduled
import org.springframework.stereotype.Service
import org.springframework.transaction.support.TransactionTemplate
import java.time.Clock
import java.time.Duration
import java.time.Instant

/**
 * The money side of blackboard quests: a poster pays the whole pay and the fee up front, the pay waits on the
 * posting, and what nobody earned goes back by post when the quest is withdrawn or runs out. Every board shares
 * one list. Off the tick: every call reads or writes the database.
 */
@Service
class BlackboardService(
  private val quests: QuestService,
  private val postings: BlackboardPostingRepository,
  private val inventoryService: InventoryService,
  private val commodityItems: CommodityItems,
  private val itemTemplates: ItemTemplateRegistry,
  private val parcels: ParcelService,
  private val escrow: BoardEscrow,
  private val assigned: AssignedCommissions,
  private val commissionExp: CommissionExp,
  private val transports: TransportCommissions,
  private val bounties: BountyCommissions,
  private val bodyguards: BodyguardCommissions,
  private val quotes: CommissionQuotes,
  private val offices: PostOffices,
  private val levelHint: QuestLevelHint,
  private val world: WorldView,
  private val out: OutMessageProcessor,
  private val transactions: TransactionTemplate,
  private val config: BlackboardConfig,
  private val clock: Clock = Clock.systemUTC(),
  /** Absent in a zone where nothing posts for the towns. */
  private val townDeliveries: TownDeliveries? = null,
  /** Absent in a zone without world events. */
  private val eventNotices: EventNotices? = null,
  private val leases: JobLeases = JobLeases.ALL_HELD,
  private val liveBags: LiveInventoryMirror = LiveInventoryMirror(world),
) {

  /** Acts on [request] and answers with the board as it now stands, and the refusal first if there was one. */
  fun handle(visit: BoardVisit, request: BlackboardRequest) {
    val refusal = act(visit, request)
    refusal?.let { out.sendToPlayer(visit.accountId, OperationErrorSMSG(it)) }
    val quote = (request as? BlackboardRequest.Quote)?.let { quotes.quote(visit, it) }
    out.sendToPlayer(visit.accountId, boardFor(visit, quote))
  }

  /** Acts on [request] without answering, for a caller with its own answer, like the web client. @return the refusal */
  fun act(visit: BoardVisit, request: BlackboardRequest): OpError? {
    return when (request) {
      BlackboardRequest.Open -> null
      is BlackboardRequest.Post -> post(visit, request)
      is BlackboardRequest.Withdraw -> withdraw(visit.masterId, request.questId)
      is BlackboardRequest.Sign -> sign(visit, request.questId)
      is BlackboardRequest.HandIn -> handIn(visit, request)
      is BlackboardRequest.PostTransport -> transports.post(visit, request)
      is BlackboardRequest.PostSpeciesBounty -> bounties.postSpecies(visit, request)
      is BlackboardRequest.PostLairBounty -> bounties.postLair(visit, request)
      is BlackboardRequest.PostOutlawBounty -> bounties.postOutlaw(visit, request)
      is BlackboardRequest.PostBodyguard -> bodyguards.post(visit, request)
      BlackboardRequest.Deliver -> deliver(visit)
      // Answered in the board window.
      is BlackboardRequest.Quote -> null
    }
  }

  fun post(visit: BoardVisit, request: BlackboardRequest.Post): OpError? {
    val coinId = commodityItems.coinItemId() ?: return OpError.REQUEST_REFUSED
    val feePercent = config.feePercentByDays[request.days]
    // The client only offers what these allow, so a refusal here is a hand-made packet.
    val isPossible = feePercent != null && request.amount in 1..config.maxAmount &&
      request.coinsEach in 1..config.maxCoinsEach && request.itemId != coinId &&
      itemTemplates.templateOf(request.itemId) != null && !itemTemplates.isBound(request.itemId)
    if (feePercent == null || !isPossible) {
      LOG.warn { "Master ${visit.masterId} sent an impossible blackboard posting: $request" }
      return OpError.REQUEST_REFUSED
    }
    if (postings.countByPosterMasterIdAndSettledFalse(visit.masterId) >= config.maxOpenPerMaster) {
      return OpError.BLACKBOARD_POSTING_LIMIT
    }

    val pay = request.amount * request.coinsEach
    val fee = BlackboardFees.feeFor(pay, feePercent)
    val draft = draftOf(visit, request)
    return escrow.post(visit, pay, fee, draft) { questId ->
      BlackboardPosting(questId, visit.masterId, request.coinsEach, pay, fee, draft.deadline)
    }
  }

  /** An open commission takes every signer; an assigned one goes to the first, against its collateral. */
  private fun sign(visit: BoardVisit, questId: Long): OpError? {
    val kind = postings.findByQuestId(questId)?.kind ?: return OpError.QUEST_CLOSED

    return when {
      kind == CommissionKind.TRANSPORT -> transports.sign(visit, questId)
      quests.isAssigned(questId) -> assigned.sign(visit, questId)
      else -> quests.accept(visit.masterId, questId, visit.worker)
    }
  }

  private fun deliver(visit: BoardVisit): OpError? {
    val settlement = visit.settlement ?: return OpError.BLACKBOARD_NOTHING_TO_HAND_IN
    val delivered = transports.deliver(visit.masterId, visit.worker?.playerBestiaId, visit.actorEntityId, settlement)

    return if (delivered > 0) null else OpError.BLACKBOARD_NOTHING_TO_HAND_IN
  }

  /**
   * Starts the notice: the quest takes no new signers, and work under way is still paid until it runs out. An
   * assigned commission somebody already took on is called off at once instead, at the price of its reward.
   */
  fun withdraw(masterId: Long, questId: Long): OpError? {
    return transactions.execute {
      val posting = postings.findLockedByQuestId(questId)
        ?.takeIf { it.posterMasterId == masterId && !it.settled && it.closesAt == null }
        ?: return@execute OpError.REQUEST_REFUSED
      if (posting.accepterMasterId != null) {
        return@execute assigned.cancel(masterId, questId)
      }
      posting.closesAt = clock.instant().plus(config.withdrawNotice)
      quests.close(questId)
      null
    }
  }

  /**
   * Hands in up to [BlackboardRequest.HandIn.amount] of what the quest wants. The goods go to the poster's mailbox at
   * once, the deliverer is paid from the posting, and the quest completes for everyone once the last unit is in.
   */
  fun handIn(visit: BoardVisit, request: BlackboardRequest.HandIn): OpError? {
    val coinId = commodityItems.coinItemId() ?: return OpError.REQUEST_REFUSED
    val quest = quests.viewFor(visit.masterId, request.questId)
      ?.takeIf { it.role == QuestView.Role.ACCEPTED }
      ?: return OpError.REQUEST_REFUSED
    if (!quest.status.takesWork) {
      return OpError.QUEST_CLOSED
    }
    if (quest.origin == QuestOrigin.TOWN) {
      return townDeliveries?.handIn(visit, quest, request.amount) ?: OpError.REQUEST_REFUSED
    }
    if (quest.assigned) {
      LOG.warn { "Master ${visit.masterId} tried to hand goods in for assigned commission ${request.questId}" }
      return OpError.REQUEST_REFUSED
    }
    val wanted = quest.objectives.single()
    val itemId = wanted.itemId ?: return OpError.REQUEST_REFUSED
    val piles = world.read { looseCopiesOf(this, visit.actorEntityId, itemId) }
    if (piles.isEmpty()) {
      return OpError.BLACKBOARD_NOTHING_TO_HAND_IN
    }

    val amount = minOf(request.amount, wanted.required - wanted.progress)
    val handed = transactions.execute { status ->
      handInLocked(visit, request.questId, itemId, piles, amount, coinId).also { if (it == null) status.setRollbackOnly() }
    } ?: return OpError.QUEST_CLOSED

    // Past the commit. A live inventory that disagrees is corrected by the next login; the database decided.
    handed.goods.forEach { liveBags.take(visit.actorEntityId, it) }
    val handedIn = handed.goods.sumOf { it.amount }
    val exp = (quest.expReward() * handedIn / wanted.required).toInt()
    commissionExp.pay(visit.masterId, request.questId, exp, visit.worker?.playerBestiaId)

    return null
  }

  private class HandedIn(val goods: List<ReservedItem>, val pay: Long)

  private fun handInLocked(
    visit: BoardVisit,
    questId: Long,
    itemId: Long,
    piles: List<Inventory.Item>,
    amount: Int,
    coinId: Long,
  ): HandedIn? {
    val posting = postings.findLockedByQuestId(questId)?.takeUnless { it.settled } ?: return null
    val goods = ArrayList<ReservedItem>()
    parcels.postInstant(posting.posterMasterId, BoardEscrow.SENDER_NAME) { parcel ->
      var left = amount
      for (pile in piles) {
        if (left <= 0) break
        inventoryService.moveToEscrow(
          visit.masterId, itemId, pile.uniqueId, minOf(left, pile.amount), parcel, pile.provenance, visit.worker?.playerBestiaId,
        )
          ?.let { goods += it; left -= it.amount }
      }
    }

    val moved = goods.sumOf { it.amount }
    val counted = quests.advanceShared(questId, objectiveIndex = 0, amount = moved, byMasterId = visit.masterId)
    if (moved == 0 || counted != moved) {
      return null
    }

    val pay = counted * posting.coinsEach
    posting.payLeft -= pay
    escrow.payInto(visit.purse, pay)
    if (quests.viewFor(visit.masterId, questId)?.status == QuestStatus.COMPLETED) {
      returnUnearnedPay(posting)
      posting.settled = true
    }

    return HandedIn(goods, pay)
  }

  @Scheduled(fixedDelay = 60 * 1000L)
  fun settleDue() {
    if (!leases.holds(JobLeases.DUE_DATES)) return

    val now = clock.instant()
    val due = postings.findAllBySettledFalseAndClosesAtBefore(now) + postings.findAllBySettledFalseAndDeadlineBefore(now)
    transactions.executeEach(due.map { it.questId }.distinct()) { questId -> settleIfDue(questId, now) }
  }

  /** Reads the posting again under its lock: since the sweep listed it, somebody may have signed or finished it. */
  private fun settleIfDue(questId: Long, now: Instant) {
    val posting = postings.findLockedByQuestId(questId)?.takeUnless { it.settled } ?: return

    when {
      posting.closesAt?.isBefore(now) == true -> settle(posting, QuestStatus.WITHDRAWN)
      !posting.deadline.isBefore(now) -> return
      posting.accepterMasterId != null -> assigned.fail(posting)
      else -> settle(posting, QuestStatus.EXPIRED)
    }
  }

  @EventListener
  fun onQuestsDeleted(event: QuestsDeletedEvent) {
    postings.deleteAllByQuestIdIn(event.questIds)
  }

  fun boardFor(visit: BoardVisit, quote: CommissionQuotes.Quote? = null): BlackboardSMSG {
    val terms = BlackboardSMSG.Terms(
      feePercentByDays = config.feePercentByDays,
      openPostings = postings.countByPosterMasterIdAndSettledFalse(visit.masterId).toInt(),
      maxPostings = config.maxOpenPerMaster,
      maxAmount = config.maxAmount,
      maxCoinsEach = config.maxCoinsEach,
    )

    // What the towns ask for comes first: it is about the place the board stands in.
    val listed = quests.boardFor(visit.masterId, QuestOrigin.TOWN) + quests.boardFor(visit.masterId, QuestOrigin.BLACKBOARD)

    val notices = visit.boardAt?.let { eventNotices?.postedAt(it.x, it.y) }.orEmpty()

    val destinations = world.read { offices.standingOffices() }.map { BlackboardSMSG.Destination(it.settlement, it.name) }

    val lairs = bounties.knownLairs(visit.masterId)

    return BlackboardSMSG(visit.boardEntityId, visit.placeName, listed, terms, notices, destinations, visit.settlement, lairs, quote)
  }

  private fun settle(posting: BlackboardPosting, status: QuestStatus) {
    quests.end(posting.questId, status)
    returnUnearnedPay(posting)
    posting.settled = true
  }

  private fun returnUnearnedPay(posting: BlackboardPosting) {
    escrow.mail(posting.posterMasterId, posting.payLeft)
    posting.payLeft = 0
  }

  private fun draftOf(visit: BoardVisit, request: BlackboardRequest.Post): QuestDraft {
    val level = levelHint.suggestedLevelOf(request.itemId)
    val exp = commissionExp.estimate(level, request.amount * config.gatherSecondsPerUnit)

    return QuestDraft(
      origin = QuestOrigin.BLACKBOARD,
      title = TextRef(
        TITLE_KEY,
        mapOf("amount" to TextArg.Number(request.amount.toLong()), "item" to TextArg.Item(request.itemId)),
      ),
      suggestedLevel = level,
      deadline = clock.instant().plus(Duration.ofDays(request.days.toLong())),
      objectives = listOf(QuestObjective(ObjectiveKind.DELIVER_ITEM, ObjectiveScope.SHARED, request.amount, request.itemId)),
      rewards = listOf(QuestReward(QuestReward.Kind.COINS_PER_UNIT, request.coinsEach), QuestReward(QuestReward.Kind.EXP, exp.toLong())),
      poster = QuestDraft.Poster(visit.masterId, visit.masterName),
    )
  }

  private companion object {
    val LOG = KotlinLogging.logger { }

    const val TITLE_KEY = "QUEST_DELIVER_TITLE"
  }
}

/** The EXP the whole quest pays, before weariness; 0 when it pays none. */
private fun QuestView.expReward(): Long {
  return rewards.firstOrNull { it.kind == QuestReward.Kind.EXP }?.amount ?: 0
}
