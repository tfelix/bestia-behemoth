package net.bestia.zone.blackboard.bounty

import io.github.oshai.kotlinlogging.KotlinLogging
import net.bestia.bnet.proto.OperationErrorProto.OpError
import net.bestia.zone.bestia.BestiaCatalogue
import net.bestia.zone.blackboard.BlackboardConfig
import net.bestia.zone.blackboard.BlackboardFees
import net.bestia.zone.blackboard.BlackboardRequest
import net.bestia.zone.blackboard.BoardEscrow
import net.bestia.zone.blackboard.BoardVisit
import net.bestia.zone.blackboard.CommissionExp
import net.bestia.zone.blackboard.CommissionKind
import net.bestia.zone.blackboard.persistence.BlackboardPosting
import net.bestia.zone.blackboard.persistence.BlackboardPostingRepository
import net.bestia.zone.compendium.CompendiumStore
import net.bestia.zone.quest.ObjectiveKind
import net.bestia.zone.quest.ObjectiveScope
import net.bestia.zone.quest.QuestArea
import net.bestia.zone.quest.QuestDraft
import net.bestia.zone.quest.QuestObjective
import net.bestia.zone.quest.QuestOrigin
import net.bestia.zone.quest.QuestReward
import net.bestia.zone.quest.QuestService
import net.bestia.zone.quest.QuestStatus
import net.bestia.zone.text.TextArg
import net.bestia.zone.text.TextRef
import org.springframework.stereotype.Service
import org.springframework.transaction.support.TransactionTemplate
import java.time.Clock
import java.time.Duration

/**
 * Bounties on a species around a town: every kill a signer makes there pays, until the issuer's count is reached.
 * See "Bounty" on the questing page of the design docs. Off the tick.
 */
@Service
class BountyCommissions(
  private val quests: QuestService,
  private val postings: BlackboardPostingRepository,
  private val escrow: BoardEscrow,
  private val commissionExp: CommissionExp,
  private val compendium: CompendiumStore,
  private val species: BestiaCatalogue,
  private val config: BlackboardConfig,
  private val transactions: TransactionTemplate,
  private val clock: Clock = Clock.systemUTC(),
) {

  fun postSpecies(visit: BoardVisit, request: BlackboardRequest.PostSpeciesBounty): OpError? {
    val feePercent = config.feePercentByDays[request.days]
    val bestia = species.find(request.speciesId)
    val boardAt = visit.boardAt
    val isPossible = feePercent != null && bestia != null && boardAt != null &&
      request.amount in 1..config.maxAmount && request.coinsEach in 1..config.maxCoinsEach
    if (feePercent == null || bestia == null || boardAt == null || !isPossible) {
      LOG.warn { "Master ${visit.masterId} sent an impossible species bounty: $request" }
      return OpError.REQUEST_REFUSED
    }
    // The board names only what the issuer knows of.
    if (!compendium.hasSeen(visit.masterId, request.speciesId)) {
      return OpError.REQUEST_REFUSED
    }
    if (postings.countByPosterMasterIdAndSettledFalse(visit.masterId) >= config.maxOpenPerMaster) {
      return OpError.BLACKBOARD_POSTING_LIMIT
    }

    val pay = request.amount * request.coinsEach
    val fee = BlackboardFees.feeFor(pay, feePercent)
    val exp = commissionExp.estimate(bestia.levelMin, request.amount * config.bountySecondsPerKill)
    val args = mapOf(
      "amount" to TextArg.Number(request.amount.toLong()),
      "species" to TextArg.Species(request.speciesId),
      "town" to TextArg.Name(visit.placeName),
    )
    val area = QuestArea.Around(boardAt.x, boardAt.y, config.bountyRadiusMetres)
    val draft = QuestDraft(
      origin = QuestOrigin.BLACKBOARD,
      title = TextRef(SPECIES_TITLE_KEY, args),
      suggestedLevel = bestia.levelMin,
      deadline = clock.instant().plus(Duration.ofDays(request.days.toLong())),
      objectives = listOf(
        QuestObjective(ObjectiveKind.KILL, ObjectiveScope.SHARED, request.amount, speciesId = request.speciesId, area = area),
      ),
      rewards = listOf(QuestReward(QuestReward.Kind.COINS_PER_UNIT, request.coinsEach), QuestReward(QuestReward.Kind.EXP, exp.toLong())),
      poster = QuestDraft.Poster(visit.masterId, visit.masterName),
    )

    return escrow.post(visit, pay, fee, draft) { questId ->
      BlackboardPosting(questId, visit.masterId, request.coinsEach, pay, fee, draft.deadline, kind = CommissionKind.BOUNTY)
    }
  }

  /** A signer made a kill the bounty asks for: it is paid at once, and the bounty ends with the last one. */
  fun recordKill(questId: Long, masterId: Long) {
    val paid = transactions.execute {
      val posting = postings.findLockedByQuestId(questId)?.takeUnless { it.settled } ?: return@execute false
      if (quests.advanceShared(questId, objectiveIndex = 0, amount = 1, byMasterId = masterId) != 1) {
        return@execute false
      }
      escrow.payIntoBag(masterId, posting.coinsEach)
      posting.payLeft -= posting.coinsEach
      if (quests.viewFor(masterId, questId)?.status == QuestStatus.COMPLETED) {
        escrow.mail(posting.posterMasterId, posting.payLeft)
        posting.payLeft = 0
        posting.settled = true
      }
      true
    }
    if (paid == true) {
      val required = quests.objectivesOf(questId).firstOrNull()?.required ?: return
      commissionExp.pay(masterId, questId, (quests.expRewardOf(questId) / required).toInt())
    }
  }

  private companion object {
    val LOG = KotlinLogging.logger { }

    const val SPECIES_TITLE_KEY = "QUEST_BOUNTY_SPECIES_TITLE"
  }
}
