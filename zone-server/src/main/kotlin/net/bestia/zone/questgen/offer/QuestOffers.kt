package net.bestia.zone.questgen.offer

import net.bestia.bnet.proto.OperationErrorProto.OpError
import net.bestia.zone.entity.observe.WorldTarget
import net.bestia.zone.fact.FactRef
import net.bestia.zone.fact.FactService
import net.bestia.zone.fact.FactSource
import net.bestia.zone.quest.ObjectiveKind
import net.bestia.zone.quest.QuestDraft
import net.bestia.zone.quest.QuestOrigin
import net.bestia.zone.quest.QuestReward
import net.bestia.zone.quest.QuestService
import net.bestia.zone.questgen.QuestgenConfig
import net.bestia.zone.questgen.persistence.StoredQuestPlan
import net.bestia.zone.questgen.persistence.StoredQuestPlanRepository
import net.bestia.zone.questgen.plan.QuestPlan
import net.bestia.zone.questgen.seed.QuestSeed
import net.bestia.zone.text.TextSubject
import net.bestia.zone.text.WorldTexts
import net.bestia.zone.workexp.FightingTimeExp
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.time.Clock
import java.util.concurrent.ConcurrentHashMap

/**
 * The plans a master can pick up now, and the picking up. A plan becomes a quest of the quest core when the
 * first master accepts it; later masters join that quest, so a unique prize is one quest and a race.
 */
@Service
class QuestOffers(
  private val plans: StoredQuestPlanRepository,
  private val quests: QuestService,
  private val facts: FactService,
  private val texts: WorldTexts,
  private val config: QuestgenConfig,
  private val rotation: HeirloomRotation,
  private val clock: Clock = Clock.systemUTC(),
  private val fightingTime: FightingTimeExp = FightingTimeExp(),
) {

  /** What a giver needs on the tick to speak of its quest. */
  class Offer(val planId: Long, val plan: QuestPlan) {

    /** What a master knows once a giver told them of this quest, whether they took it or not. */
    val clue: FactRef
      get() = clueOf(planId)
  }

  /** Read on the tick by the conversation, written off it by [refresh]. */
  private val byStart = ConcurrentHashMap<WorldTarget, Offer>()

  /** Plans a master may join further along, by the grave that lies on their way. Read on the tick. */
  private val byGrave = ConcurrentHashMap<WorldTarget, Offer>()

  /** Who took each plan that has a grave on its way or an heirloom at its end. Read on the tick. */
  private val holdersByPlan = ConcurrentHashMap<Long, Set<Long>>()

  /** The heirloom plans by the fallen soldier, whether or not his family asks this week. Read on the tick. */
  private val byRemains = ConcurrentHashMap<WorldTarget, Offer>()

  fun at(start: WorldTarget): Offer? {
    return byStart[start]
  }

  /** The plan whose trail passes [grave], so a master who knows of it can join there. */
  fun leadAt(grave: WorldTarget): Offer? {
    return byGrave[grave]
  }

  /** The heirloom plan of the family whose head is [head], whether or not it asks this week. */
  fun heirloomOf(head: WorldTarget): Offer? {
    return byRemains.values.firstOrNull { it.plan.startsAt == head }
  }

  /** The heirloom plans [masterId] took, finished or not. */
  fun heirloomsHeldBy(masterId: Long): List<Offer> {
    return byRemains.values.filter { isHeldBy(it.planId, masterId) }
  }

  /** The plan for the heirloom that lies with the fallen soldier at [remains]. */
  fun heirloomAt(remains: WorldTarget): Offer? {
    return byRemains[remains]
  }

  fun isHeldBy(planId: Long, masterId: Long): Boolean {
    return holdersByPlan[planId]?.contains(masterId) == true
  }

  /** Reads again what can be picked up. Called whenever a plan starts or stops being offered. */
  @Transactional(readOnly = true)
  fun refresh() {
    val acceptable = plans.findAllByStateIn(StoredQuestPlan.State.entries.filter { it.canBeAccepted })
    val asking = rotation.askingNow(acceptable)
    val open = acceptable
      .filter { !HeirloomRotation.isHeirloom(it) || it.id in asking }
      .associate { it.plan.startsAt to Offer(it.id, it.plan) }
    byStart.keys.retainAll(open.keys)
    byStart.putAll(open)

    val graves = acceptable
      .flatMap { stored -> gravesOnTheWay(stored.plan).map { it to Offer(stored.id, stored.plan) } }
      .toMap()
    byGrave.keys.retainAll(graves.keys)
    byGrave.putAll(graves)

    val heirlooms = acceptable
      .filter(HeirloomRotation::isHeirloom)
      .mapNotNull { stored -> remainsOf(stored.plan)?.let { it to Offer(stored.id, stored.plan) } }
      .toMap()
    byRemains.keys.retainAll(heirlooms.keys)
    byRemains.putAll(heirlooms)

    val holders = acceptable
      .filter { gravesOnTheWay(it.plan).isNotEmpty() || HeirloomRotation.isHeirloom(it) }
      .associate { stored -> stored.id to stored.questId?.let(quests::holdersOf).orEmpty() }
    holdersByPlan.keys.retainAll(holders.keys)
    holdersByPlan.putAll(holders)
  }

  /**
   * Puts a plan that starts at a town on the boards. A board lists quests, so this one becomes a quest at once
   * and not with its first master. The town pays per unit, a little above its market price.
   */
  @Transactional
  fun postOnBoard(stored: StoredQuestPlan, coinsEach: Long?, townName: String) {
    val plain = draftOf(stored.id, stored.plan)
    val draft = plain.copy(
      origin = QuestOrigin.TOWN,
      rewards = coinsEach?.let { listOf(QuestReward(QuestReward.Kind.COINS_PER_UNIT, it)) } ?: plain.rewards,
      issuer = townName,
    )
    stored.questId = quests.create(draft).id
  }

  /** @return the refusal, or null when the quest is now in [masterId]'s log. */
  @Transactional
  fun accept(masterId: Long, planId: Long): OpError? {
    return join(masterId, planId) { plan -> Joining(plan.startsAt, stage = 0, FactSource.TOWNSFOLK) }
  }

  /**
   * Joins at the step done at [grave]: a master who reads the epitaph of the relic's keeper and knew of the quest
   * picks up the trail there, and skips the steps before it.
   *
   * @return the refusal, or null when the quest is now in [masterId]'s log.
   */
  @Transactional
  fun acceptAt(masterId: Long, planId: Long, grave: WorldTarget): OpError? {
    return join(masterId, planId) { plan ->
      plan.steps.firstOrNull { it.objective.target == grave && it.objective.afterChoice == null }
        ?.let { Joining(grave, it.objective.stage, FactSource.CARRIER) }
    }
  }

  /** Where a master comes into a quest, and what they learned there. */
  private class Joining(val at: WorldTarget, val stage: Int, val source: FactSource)

  private fun join(masterId: Long, planId: Long, joiningOf: (QuestPlan) -> Joining?): OpError? {
    val stored = plans.findLocked(planId)?.takeIf { it.state.canBeAccepted } ?: return OpError.QUEST_CLOSED
    val joining = joiningOf(stored.plan) ?: return OpError.REQUEST_REFUSED
    if (doneOf(planId) in facts.factsOf(masterId)) {
      return OpError.REQUEST_REFUSED
    }
    if (isFull(stored)) {
      return OpError.QUEST_CLOSED
    }
    val questId = stored.questId ?: quests.create(draftOf(stored.id, stored.plan)).id.also {
      stored.questId = it
      stored.state = StoredQuestPlan.State.RUNNING
    }

    quests.accept(masterId, questId, fromStage = joining.stage)?.let { return it }
    doTheStepAt(masterId, questId, stored.plan, joining)
    holdersByPlan.merge(planId, setOf(masterId), Set<Long>::plus)

    return null
  }

  /** Only so many may carry one piece of news, or a whole server would carry it. */
  private fun isFull(stored: StoredQuestPlan): Boolean {
    val questId = stored.questId ?: return false

    return stored.plan.seed.news != null && quests.holdersOf(questId).size >= config.newsMaxCarriers
  }

  /**
   * The master stands where they join: before the giver, or at the grave. So a step there that is "hear them
   * out" or "read the epitaph" is done as they accept.
   */
  private fun doTheStepAt(masterId: Long, questId: Long, plan: QuestPlan, joining: Joining) {
    val index = plan.steps.indexOfFirst { it.objective.stage == joining.stage }
    val step = plan.steps.getOrNull(index)?.takeIf { it.objective.target == joining.at } ?: return

    quests.advancePersonal(masterId, questId, objectiveIndex = index, amount = step.objective.required)
    step.teaches.forEach { facts.learn(masterId, it, joining.source) }
  }

  private fun remainsOf(plan: QuestPlan): WorldTarget? {
    return plan.steps.firstNotNullOfOrNull { step -> step.objective.target?.takeIf { it.kind == WorldTarget.Kind.REMAINS } }
  }

  /** The graves a master reads on the way, before any choice. A trail cannot be picked up behind a decide. */
  private fun gravesOnTheWay(plan: QuestPlan): List<WorldTarget> {
    val firstDecide = plan.steps.firstOrNull { it.objective.kind == ObjectiveKind.DECIDE }?.objective?.stage ?: Int.MAX_VALUE

    return plan.steps
      .filter { it.objective.target?.kind == WorldTarget.Kind.GRAVE && it.objective.stage in 1 until firstDecide }
      .mapNotNull { it.objective.target }
  }

  /** As [net.bestia.zone.questgen.ending.QuestRewards.expFor] pays it at the end. */
  private fun expFor(plan: QuestPlan): Int {
    return fightingTime.expFor(plan.suggestedLevel, config.expFightingSeconds, config.expMaxLevelShare)
  }

  /** Each step's line gets the id of the text written for it, when the text job wrote one. */
  private fun draftOf(planId: Long, plan: QuestPlan): QuestDraft {
    val objectives = plan.steps.mapIndexed { step, planned ->
      val line = planned.objective.text ?: return@mapIndexed planned.objective
      planned.objective.copy(text = texts.attach(line, TextSubject.questStep(planId, step)))
    }

    return QuestDraft(
      origin = QuestOrigin.WORLD,
      title = plan.title,
      suggestedLevel = plan.suggestedLevel,
      deadline = clock.instant().plus(if (plan.seed.kind == QuestSeed.Kind.HEIRLOOM) config.heirloomRunsFor else config.questRunsFor),
      objectives = objectives,
      // Coins and honor depend on how it ends, and the town's treasury then. The experience is known now.
      rewards = listOf(QuestReward(QuestReward.Kind.EXP, expFor(plan).toLong())),
    )
  }

  companion object {

    /** A master who heard of a quest may later pick up its trail elsewhere, at the grave of a keeper. */
    fun clueOf(planId: Long): FactRef {
      return FactRef(FactRef.Subject.CLUE, planId, FactRef.Aspect.TALE)
    }

    /** A master who finished a quest that each does alone knows how it ended for them, and does not do it again. */
    fun doneOf(planId: Long): FactRef {
      return FactRef(FactRef.Subject.CLUE, planId, FactRef.Aspect.FATE)
    }
  }
}
