package net.bestia.zone.questgen.offer

import net.bestia.bnet.proto.OperationErrorProto.OpError
import net.bestia.zone.entity.observe.WorldTarget
import net.bestia.zone.fact.FactRef
import net.bestia.zone.fact.FactService
import net.bestia.zone.fact.FactSource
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

  /** The running quests whose artifact a town wants back, by the town. Read on the tick. */
  private val byHome = ConcurrentHashMap<Int, Offer>()

  fun at(start: WorldTarget): Offer? {
    return byStart[start]
  }

  /** The running quest that ends with something brought to [settlement], if there is one. */
  fun broughtTo(settlement: Int): Offer? {
    return byHome[settlement]
  }

  /** Reads again what can be picked up. Called whenever a plan starts or stops being offered. */
  @Transactional(readOnly = true)
  fun refresh() {
    val open = plans.findAllByStateIn(StoredQuestPlan.State.entries.filter { it.canBeAccepted })
      .associate { it.plan.startsAt to Offer(it.id, it.plan) }
    byStart.keys.retainAll(open.keys)
    byStart.putAll(open)

    val awaited = plans.findAllByState(StoredQuestPlan.State.RUNNING)
      .mapNotNull { stored -> stored.plan.broughtTo?.let { it to Offer(stored.id, stored.plan) } }
      .toMap()
    byHome.keys.retainAll(awaited.keys)
    byHome.putAll(awaited)
  }

  /**
   * Puts a plan that starts at a town on the boards. A board lists quests, so this one becomes a quest at once
   * and not with its first master. The town pays per unit, a little above its market price.
   */
  @Transactional
  fun postOnBoard(stored: StoredQuestPlan, coinsEach: Long, townName: String) {
    val draft = draftOf(stored.id, stored.plan).copy(
      origin = QuestOrigin.TOWN,
      rewards = listOf(QuestReward(QuestReward.Kind.COINS_PER_UNIT, coinsEach)),
      issuer = townName,
    )
    stored.questId = quests.create(draft).id
  }

  /** @return the refusal, or null when the quest is now in [masterId]'s log. */
  @Transactional
  fun accept(masterId: Long, planId: Long): OpError? {
    val stored = plans.findLocked(planId)?.takeIf { it.state.canBeAccepted } ?: return OpError.QUEST_CLOSED
    if (isFull(stored)) {
      return OpError.QUEST_CLOSED
    }
    val questId = stored.questId ?: quests.create(draftOf(stored.id, stored.plan)).id.also {
      stored.questId = it
      stored.state = StoredQuestPlan.State.RUNNING
    }

    quests.accept(masterId, questId)?.let { return it }
    hearTheGiverOut(masterId, questId, stored.plan)

    return null
  }

  /** A quest each master does alone takes only so many, or a whole server would carry one piece of news. */
  private fun isFull(stored: StoredQuestPlan): Boolean {
    val questId = stored.questId ?: return false

    return stored.plan.seed.uniqueness == QuestSeed.Uniqueness.PERSONAL && quests.holdersOf(questId).size >= config.newsMaxCarriers
  }

  /** The master stands before the giver, so a first step that is "hear them out" is done as they accept. */
  private fun hearTheGiverOut(masterId: Long, questId: Long, plan: QuestPlan) {
    val first = plan.steps.first()
    if (first.objective.target != plan.startsAt) {
      return
    }

    quests.advancePersonal(masterId, questId, objectiveIndex = 0, amount = first.objective.required)
    first.teaches.forEach { facts.learn(masterId, it, FactSource.TOWNSFOLK) }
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
      deadline = clock.instant().plus(config.questRunsFor),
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
  }
}
