package net.bestia.zone.blackboard

import io.github.oshai.kotlinlogging.KotlinLogging
import net.bestia.bnet.proto.OperationErrorProto.OpError
import net.bestia.zone.account.persistence.MasterRepository
import net.bestia.zone.blackboard.persistence.BlackboardPosting
import net.bestia.zone.blackboard.persistence.BlackboardPostingRepository
import net.bestia.zone.blackboard.transport.TransportCargo
import net.bestia.zone.economy.SharedPurse
import net.bestia.zone.ecs.core.WorldView
import net.bestia.zone.honor.HonorAct
import net.bestia.zone.honor.HonorEvents
import net.bestia.zone.honor.HonorService
import net.bestia.zone.identity.MasterEntityResolver
import net.bestia.zone.item.persistence.ItemContainer
import net.bestia.zone.persistence.afterCommit
import net.bestia.zone.quest.AssignedQuestDroppedEvent
import net.bestia.zone.quest.QuestDraft
import net.bestia.zone.quest.QuestReward
import net.bestia.zone.quest.QuestService
import net.bestia.zone.quest.QuestStatus
import org.springframework.context.event.EventListener
import org.springframework.data.repository.findByIdOrNull
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import org.springframework.transaction.support.TransactionTemplate
import java.time.Duration

/**
 * Commissions one master takes on alone, against collateral: see "Open vs. Assigned" and "Collateral" on the
 * questing page of the design docs. The posting holds the reward and, once somebody signed, the collateral; every
 * way the job can end moves both. Off the tick.
 */
@Service
class AssignedCommissions(
  private val quests: QuestService,
  private val postings: BlackboardPostingRepository,
  private val escrow: BoardEscrow,
  private val commissionExp: CommissionExp,
  private val cargo: TransportCargo,
  private val honor: HonorEvents,
  private val honorService: HonorService,
  private val masterRepository: MasterRepository,
  private val bestias: BestiaEntities,
  private val masters: MasterEntityResolver,
  private val world: WorldView,
  private val config: BlackboardConfig,
  private val transactions: TransactionTemplate,
) {

  /** What a commission type hands in to put an assigned commission on the boards. */
  data class Terms(
    val kind: CommissionKind,
    val reward: Long,
    val days: Int,
    val jobTime: Duration,
    /** The level the collateral is measured by: the cargo's item level, the target's, the issuer's. */
    val subjectLevel: Int,
    /** How long the job takes, which its EXP is priced by; see [CommissionExp.estimate]. */
    val effortSeconds: Double,
    /** The quest the commission is, without the assignment, which this adds. */
    val draft: QuestDraft,
    /** A Transport's route and the item level of its goods. */
    val origin: Int? = null,
    val destination: Int? = null,
    val cargoLevel: Int = 0,
  ) {

    fun postingOf(questId: Long, posterMasterId: Long, fee: Long, draft: QuestDraft, collateral: Long): BlackboardPosting {
      return BlackboardPosting(
        questId, posterMasterId, coinsEach = 0, payLeft = reward, feePaid = fee, deadline = draft.deadline,
        kind = kind, collateral = collateral, originSettlement = origin, destinationSettlement = destination,
        cargoLevel = cargoLevel, cargo = if (kind == CommissionKind.TRANSPORT) ItemContainer(ItemContainer.Type.MAIL) else null,
      )
    }
  }

  /**
   * [stow] takes the type's goods along, inside the posting's transaction; null undoes the posting.
   *
   * @return the refusal, or null when the commission is on the boards
   */
  fun post(visit: BoardVisit, terms: Terms, stow: (BlackboardPosting) -> BlackboardPosting? = { it }): OpError? {
    val feePercent = config.feePercentByDays[terms.days]
    val isPossible = feePercent != null && terms.reward in 1..config.maxCoinsEach * config.maxAmount &&
      terms.jobTime >= config.minJobTime && terms.jobTime <= config.maxJobTime
    if (feePercent == null || !isPossible) {
      LOG.warn { "Master ${visit.masterId} sent an impossible ${terms.kind} commission: $terms" }
      return OpError.REQUEST_REFUSED
    }
    if (postings.countByPosterMasterIdAndSettledFalse(visit.masterId) >= config.maxOpenPerMaster) {
      return OpError.BLACKBOARD_POSTING_LIMIT
    }

    val collateral = BlackboardFees.collateralFor(terms.subjectLevel, terms.reward, config)
    val exp = commissionExp.estimate(terms.draft.suggestedLevel, terms.effortSeconds)
    val draft = terms.draft.copy(
      assigned = true, stake = collateral, jobTime = terms.jobTime,
      rewards = listOf(QuestReward(QuestReward.Kind.COINS, terms.reward), QuestReward(QuestReward.Kind.EXP, exp.toLong())),
    )
    val fee = BlackboardFees.feeFor(terms.reward, feePercent)
    return escrow.post(visit, terms.reward, fee, draft) { questId ->
      stow(terms.postingOf(questId, visit.masterId, fee, draft, collateral).also { it.posterBestiaId = visit.worker?.playerBestiaId })
    }
  }

  /**
   * Takes the collateral from the signer's bag and gives the commission to it alone. [onTaken] adds what the type
   * hands over with it, in the same transaction; a refusal from it undoes the signing.
   */
  fun sign(visit: BoardVisit, questId: Long, onTaken: (BlackboardPosting) -> OpError? = { null }): OpError? {
    return transactions.execute { status ->
      val refusal = signLocked(visit, questId, onTaken)
      if (refusal != null) {
        status.setRollbackOnly()
      }
      refusal
    }
  }

  private fun signLocked(visit: BoardVisit, questId: Long, onTaken: (BlackboardPosting) -> OpError?): OpError? {
    val posting = postings.findLockedByQuestId(questId)?.takeUnless { it.settled } ?: return OpError.QUEST_CLOSED
    if (posting.accepterMasterId != null) {
      return OpError.QUEST_TAKEN
    }
    if (!escrow.takeFrom(visit.purse, posting.collateral)) {
      return OpError.COMMISSION_CANNOT_AFFORD_COLLATERAL
    }
    quests.assign(visit.masterId, questId, visit.worker)?.let { return it }

    posting.accepterMasterId = visit.masterId
    posting.accepterBestiaId = visit.worker?.playerBestiaId
    posting.brokerSettlement = visit.settlement
    posting.deadline = requireNotNull(quests.deadlineOf(questId))

    return onTaken(posting)
  }

  /**
   * The accepter did the job: the reward and its collateral go into its bag, and the town that brokered it thinks
   * better of it. Joins the caller's transaction, so a delivery and its pay are one change.
   *
   * @return false when the commission was not running, such as one that already ran out
   */
  @Transactional
  fun complete(questId: Long): Boolean {
    val posting = postings.findLockedByQuestId(questId)?.takeUnless { it.settled } ?: return false
    val accepter = posting.accepterMasterId ?: return false

    val worker = posting.accepterBestiaId
    quests.end(questId, QuestStatus.COMPLETED)
    escrow.payInto(SharedPurse.Owner(accepter, worker, worker?.let(bestias::liveEntityOf)), posting.payLeft + posting.collateral)
    settle(posting)
    commissionExp.pay(accepter, questId, quests.expRewardOf(questId).toInt(), worker)
    posting.brokerSettlement?.let { broker -> recordHonor(accepter, broker, HonorAct.COMPLETE_COMMISSION) }

    return true
  }

  /** The issuer calls off a commission somebody is working on: it pays the whole reward for the trouble. */
  @Transactional
  fun cancel(issuerMasterId: Long, questId: Long): OpError? {
    val posting = postings.findLockedByQuestId(questId)
      ?.takeIf { it.posterMasterId == issuerMasterId && !it.settled }
      ?: return OpError.REQUEST_REFUSED
    val accepter = posting.accepterMasterId ?: return OpError.REQUEST_REFUSED

    quests.end(questId, QuestStatus.WITHDRAWN)
    escrow.mail(accepter, posting.payLeft + posting.collateral)
    cargo.unload(posting)
    settle(posting)

    return null
  }

  /**
   * The job time ran out, or the job cannot be done any more, such as a crate somebody else broke open. That is a
   * genuine attempt, whatever the reason: each side gets half the collateral.
   */
  @Transactional
  fun fail(posting: BlackboardPosting) {
    val accepter = posting.accepterMasterId ?: return
    val toIssuer = posting.collateral / 2

    quests.end(posting.questId, QuestStatus.FAILED)
    escrow.mail(posting.posterMasterId, posting.payLeft + toIssuer)
    escrow.mail(accepter, posting.collateral - toIssuer)
    cargo.unload(posting)
    settle(posting)
  }

  /**
   * What the job was about is gone without the accepter's fault, such as a boss somebody else killed. The reward
   * goes home and the accepter gets its collateral back.
   */
  @Transactional
  fun targetGone(posting: BlackboardPosting) {
    quests.end(posting.questId, QuestStatus.SUPERSEDED)
    escrow.mail(posting.posterMasterId, posting.payLeft)
    posting.accepterMasterId?.let { escrow.mail(it, posting.collateral) }
    cargo.unload(posting)
    settle(posting)
  }

  /** The accepter gave the job up. The issuer keeps all of the collateral, and the town remembers. */
  @EventListener
  fun onDropped(event: AssignedQuestDroppedEvent) {
    val posting = postings.findLockedByQuestId(event.questId)?.takeUnless { it.settled } ?: return

    escrow.mail(posting.posterMasterId, posting.payLeft + posting.collateral)
    cargo.unload(posting)
    settle(posting)
    posting.brokerSettlement?.let { broker -> recordHonor(event.masterId, broker, HonorAct.ABANDON_COMMISSION) }
  }

  private fun settle(posting: BlackboardPosting) {
    posting.payLeft = 0
    posting.settled = true
  }

  /**
   * The master answers for a job, whoever of its side did it. Played, it gains or loses global honor too; when only
   * one of its bestias is in the world, the brokering town still remembers.
   */
  private fun recordHonor(masterId: Long, broker: Int, act: HonorAct) {
    afterCommit {
      val masterEntityId = masters.playedMasterEntityOf(masterId)
      if (masterEntityId != null) {
        world.post {
          if (act == HonorAct.COMPLETE_COMMISSION) honor.completedCommission(this, masterEntityId, broker)
          else honor.abandonedCommission(this, masterEntityId, broker)
        }
      } else {
        val name = masterRepository.findByIdOrNull(masterId)?.name ?: return@afterCommit
        honorService.changeSettlement(masterId, name, broker, honorService.localAmountOf(act))
      }
    }
  }

  private companion object {
    val LOG = KotlinLogging.logger { }
  }
}
