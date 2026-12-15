package net.bestia.zone.questgen.ending

import io.github.oshai.kotlinlogging.KotlinLogging
import net.bestia.worldgen.core.ActorType
import net.bestia.worldgen.core.EventKind
import net.bestia.zone.chronicle.WorldFactRecordedEvent
import net.bestia.zone.fact.FactRef
import net.bestia.zone.fact.FactService
import net.bestia.zone.fact.FactSource
import net.bestia.zone.persistence.afterCommit
import net.bestia.zone.quest.QuestService
import net.bestia.zone.quest.QuestStageDoneEvent
import net.bestia.zone.quest.QuestStatus
import net.bestia.zone.questgen.QuestgenConfig
import net.bestia.zone.questgen.ending.QuestRewards.Ending
import net.bestia.zone.questgen.offer.QuestOffers
import net.bestia.zone.questgen.persistence.StoredQuestPlan.State
import net.bestia.zone.questgen.persistence.StoredQuestPlanRepository
import net.bestia.zone.questgen.seed.QuestSeed
import org.springframework.context.event.EventListener
import org.springframework.stereotype.Component

/**
 * Ends the quests of the world. Both listeners run inside the transaction that published the event, so a quest
 * and its plan end together with what ended them.
 */
@Component
class QuestEndings(
  private val plans: StoredQuestPlanRepository,
  private val quests: QuestService,
  private val offers: QuestOffers,
  private val rewards: QuestRewards,
  private val news: NewsArrivals,
  private val facts: FactService,
  private val config: QuestgenConfig,
) {

  /** An artifact somebody took is no longer lost: nobody can take up its quest, and for the others it is over. */
  @EventListener
  fun onWorldFact(event: WorldFactRecordedEvent) {
    val artifact = event.actors.first().takeIf { event.kind == EventKind.ARTIFACT_TAKEN && it.type == ActorType.ARTIFACT } ?: return
    val finder = event.by

    plans.findAllBySeedKindAndSubjectTypeAndSubjectIndex(QuestSeed.Kind.LOST_RELIC, ActorType.ARTIFACT, artifact.index)
      .forEach { plan ->
        val questId = plan.questId
        val finderIsInQuest = questId != null && finder != null && finder.masterId in quests.holdersOf(questId)
        if (questId != null) {
          val losers = quests.supersede(questId, finder?.masterId, finder?.name ?: "")
          // Who was faster is a lead too: the losers learn what became of the artifact, and so who to ask for it.
          losers.forEach { facts.learn(it, FactRef(FactRef.Subject.ARTIFACT, artifact.index.toLong(), FactRef.Aspect.FATE), FactSource.REWARD) }
        }
        // A finder who is in the quest ends the plan with their last step, which may still be ahead.
        if (!finderIsInQuest && plan.state != State.ENDED) {
          plan.state = State.ENDED
        }
      }
    afterCommit { offers.refresh() }
  }

  /**
   * The master who did the last step has finished the quest. In a race that is the one who took the prize, and
   * the quest is over. A quest each master does alone stays open for the others for a while.
   */
  @EventListener
  fun onStageDone(event: QuestStageDoneEvent) {
    if (!event.wasLast) {
      return
    }
    val plan = plans.findByQuestId(event.questId) ?: return

    // Everybody in on the blow that felled a boss finished, so its quest stays open for the rest of that kill; the
    // director ends it once the boss's story is closed.
    if (plan.plan.seed.uniqueness == QuestSeed.Uniqueness.PERSONAL || plan.plan.seed.kind == QuestSeed.Kind.SLAY_BOSS) {
      quests.completeFor(event.masterId, event.questId)
      facts.learn(event.masterId, QuestOffers.doneOf(plan.id), FactSource.REWARD)
      // News counts as known a while after the first one told it; a family waits for each master in turn.
      if (plan.plan.seed.news != null) {
        quests.endNoLaterThan(event.questId, config.newsOpenAfterFirst)
      }
    } else {
      quests.end(event.questId, QuestStatus.COMPLETED)
      plan.state = State.ENDED
    }
    val ending = Ending.of(plan.plan, lastStage = event.stage)
    LOG.info { "Master ${event.masterId} finished the ${plan.plan.motif} quest of ${plan.plan.seed.subject}: $ending" }
    afterCommit {
      offers.refresh()
      rewards.pay(event.masterId, plan.plan, ending)
      news.arrive(plan.plan)
    }
  }

  private companion object {
    val LOG = KotlinLogging.logger { }
  }
}
