package net.bestia.zone.blackboard.bounty

import io.github.oshai.kotlinlogging.KotlinLogging
import net.bestia.bnet.proto.OperationErrorProto.OpError
import net.bestia.zone.account.persistence.MasterRepository
import net.bestia.zone.battle.ecs.effects.StatusEffects
import net.bestia.zone.battle.ecs.level.Level
import net.bestia.zone.battle.status.StatusEffectId
import net.bestia.zone.bestia.BestiaCatalogue
import net.bestia.zone.blackboard.AssignedCommissions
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
import net.bestia.zone.ecs.core.World
import net.bestia.zone.ecs.core.WorldView
import net.bestia.zone.entity.observe.WorldTarget
import net.bestia.zone.honor.ecs.Honor
import net.bestia.zone.identity.MasterEntityResolver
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
import net.bestia.zone.util.EntityId
import net.bestia.zone.worldboss.WorldBossLairService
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
  private val assigned: AssignedCommissions,
  private val lairs: WorldBossLairService,
  private val world: WorldView,
  private val masterRepository: MasterRepository,
  private val masters: MasterEntityResolver,
  private val config: BlackboardConfig,
  private val transactions: TransactionTemplate,
  private val clock: Clock = Clock.systemUTC(),
) {

  /** A world boss the viewer may put a bounty on: one it has seen, still alive in its lair. */
  data class KnownLair(val featureId: Long, val speciesId: Long, val x: Long, val y: Long)

  fun knownLairs(masterId: Long): List<KnownLair> {
    val standing = world.read { lairs.lairs.filterNot { lairs.isSlain(it.identity.featureId) } }

    return standing
      .filter { compendium.hasSeen(masterId, it.bestiaId) }
      .map { KnownLair(it.identity.featureId, it.bestiaId, it.position.x, it.position.y) }
  }

  fun postLair(visit: BoardVisit, request: BlackboardRequest.PostLairBounty): OpError? {
    val lair = knownLairs(visit.masterId).firstOrNull { it.featureId == request.lairFeatureId }
    val feePercent = config.feePercentByDays[request.days]
    if (lair == null || feePercent == null || request.reward !in 1..config.maxCoinsEach * config.maxAmount) {
      LOG.warn { "Master ${visit.masterId} sent an impossible lair bounty: $request" }
      return OpError.REQUEST_REFUSED
    }
    if (postings.countByPosterMasterIdAndSettledFalse(visit.masterId) >= config.maxOpenPerMaster) {
      return OpError.BLACKBOARD_POSTING_LIMIT
    }

    val level = species.byId(lair.speciesId).levelMin + config.bountyBossLevelBonus
    val draft = QuestDraft(
      origin = QuestOrigin.BLACKBOARD,
      title = TextRef(LAIR_TITLE_KEY, mapOf("species" to TextArg.Species(lair.speciesId))),
      suggestedLevel = level,
      deadline = clock.instant().plus(Duration.ofDays(request.days.toLong())),
      objectives = listOf(
        QuestObjective(
          ObjectiveKind.KILL, ObjectiveScope.SHARED, 1, speciesId = lair.speciesId, target = WorldTarget.lair(lair.featureId),
        ),
      ),
      rewards = emptyList(),
      poster = QuestDraft.Poster(visit.masterId, visit.masterName),
    )

    val jobMinutes = request.jobMinutes
    if (jobMinutes != null) {
      val terms = AssignedCommissions.Terms(
        CommissionKind.BOUNTY, request.reward, request.days, Duration.ofMinutes(jobMinutes.toLong()), level,
        config.bountyBossSeconds, draft,
      )
      return assigned.post(visit, terms)
    }

    val exp = commissionExp.estimate(level, config.bountyBossSeconds)
    val open = draft.copy(
      rewards = listOf(QuestReward(QuestReward.Kind.COINS, request.reward), QuestReward(QuestReward.Kind.EXP, exp.toLong())),
    )
    val fee = BlackboardFees.feeFor(request.reward, feePercent)

    return escrow.post(visit, request.reward, fee, open) { questId ->
      BlackboardPosting(questId, visit.masterId, coinsEach = 0, payLeft = request.reward, feePaid = fee, open.deadline, kind = CommissionKind.BOUNTY)
    }
  }

  /**
   * A bounty on a master who carries the Dishonored or the Thief mark now. It has to be in the world, so the board
   * can see the mark; it must still carry one when it dies for the bounty to pay.
   */
  fun postOutlaw(visit: BoardVisit, request: BlackboardRequest.PostOutlawBounty): OpError? {
    val feePercent = config.feePercentByDays[request.days]
    val target = masterRepository.findByName(request.masterName)?.takeIf { it.id != visit.masterId }
    if (target == null || feePercent == null || request.reward !in 1..config.maxCoinsEach * config.maxAmount) {
      LOG.warn { "Master ${visit.masterId} sent an impossible outlaw bounty: $request" }
      return OpError.REQUEST_REFUSED
    }
    val level = masters.playedMasterEntityOf(target.id)?.let { entity ->
      world.read { if (isMarked(this, entity)) get(entity, Level::class)?.level ?: 1 else null }
    } ?: return OpError.BOUNTY_TARGET_NOT_MARKED
    if (postings.countByPosterMasterIdAndSettledFalse(visit.masterId) >= config.maxOpenPerMaster) {
      return OpError.BLACKBOARD_POSTING_LIMIT
    }

    val exp = commissionExp.estimate(level, config.bountyOutlawSeconds)
    val name = TextArg.Name(target.name)
    val draft = QuestDraft(
      origin = QuestOrigin.BLACKBOARD,
      title = TextRef(OUTLAW_TITLE_KEY, mapOf("name" to name)),
      suggestedLevel = level,
      deadline = clock.instant().plus(Duration.ofDays(request.days.toLong())),
      objectives = listOf(
        QuestObjective(
          ObjectiveKind.KILL, ObjectiveScope.SHARED, 1, target = WorldTarget.master(target.id),
          text = TextRef(OUTLAW_OBJECTIVE_KEY, mapOf("name" to name)),
        ),
      ),
      rewards = listOf(QuestReward(QuestReward.Kind.COINS, request.reward), QuestReward(QuestReward.Kind.EXP, exp.toLong())),
      poster = QuestDraft.Poster(visit.masterId, visit.masterName),
    )
    val fee = BlackboardFees.feeFor(request.reward, feePercent)

    return escrow.post(visit, request.reward, fee, draft) { questId ->
      BlackboardPosting(questId, visit.masterId, coinsEach = 0, payLeft = request.reward, feePaid = fee, draft.deadline, kind = CommissionKind.BOUNTY)
    }
  }

  /** A signer killed the marked master: the whole reward is its, and the bounty is done. */
  fun outlawKilled(questId: Long, killerMasterId: Long) {
    val paid = transactions.execute {
      val posting = postings.findLockedByQuestId(questId)?.takeUnless { it.settled } ?: return@execute false
      if (killerMasterId !in quests.acceptersOf(questId)) return@execute false

      escrow.payIntoBag(killerMasterId, posting.payLeft)
      quests.end(questId, QuestStatus.COMPLETED)
      posting.payLeft = 0
      posting.settled = true
      true
    }
    if (paid == true) {
      commissionExp.pay(killerMasterId, questId, quests.expRewardOf(questId).toInt())
    }
  }

  private fun isMarked(world: World, master: EntityId): Boolean {
    val honor = world.get(master, Honor::class)?.shownValue ?: return false

    return honor < 0 || world.get(master, StatusEffects::class)?.hasEffect(StatusEffectId.THIEF.id) == true
  }

  /**
   * The boss of a lair bounty died. [shares] is every master's share of the damage. An assigned bounty pays its
   * accepter when it dealt the most; an open one splits the reward among the signers by their shares.
   */
  fun lairKilled(questId: Long, shares: Map<Long, Float>) {
    val earned = transactions.execute {
      val posting = postings.findLockedByQuestId(questId)?.takeUnless { it.settled } ?: return@execute emptyMap()
      val accepter = posting.accepterMasterId
      if (quests.isAssigned(questId)) {
        val top = shares.maxByOrNull { it.value }?.key
        if (accepter != null && top == accepter) assigned.complete(questId) else assigned.targetGone(posting)
        return@execute emptyMap()
      }

      val signers = quests.acceptersOf(questId)
      val signerShares = shares.filterKeys { it in signers }
      val total = signerShares.values.sum()
      if (signerShares.isEmpty() || total <= 0f) {
        assigned.targetGone(posting)
        return@execute emptyMap()
      }
      val split = splitByShare(posting.payLeft, signerShares.mapValues { it.value / total })
      split.forEach { (masterId, coins) -> escrow.payIntoBag(masterId, coins) }
      quests.end(questId, QuestStatus.COMPLETED)
      posting.payLeft = 0
      posting.settled = true
      signerShares.mapValues { it.value / total }
    }.orEmpty()

    val exp = quests.expRewardOf(questId)
    earned.forEach { (masterId, share) -> commissionExp.pay(masterId, questId, (exp * share).toInt()) }
  }

  /** Floors every part and gives the coins that rounding leaves over to the largest share, so the pot is paid out whole. */
  private fun splitByShare(pot: Long, shares: Map<Long, Float>): Map<Long, Long> {
    val parts = shares.mapValues { (_, share) -> (pot * share).toLong() }.toMutableMap()
    val top = shares.maxBy { it.value }.key
    parts[top] = parts.getValue(top) + (pot - parts.values.sum())

    return parts
  }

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
    const val LAIR_TITLE_KEY = "QUEST_BOUNTY_LAIR_TITLE"
    const val OUTLAW_TITLE_KEY = "QUEST_BOUNTY_OUTLAW_TITLE"
    const val OUTLAW_OBJECTIVE_KEY = "QUEST_BOUNTY_OUTLAW_OBJECTIVE"
  }
}
