package net.bestia.zone.questgen.ending

import net.bestia.worldgen.core.Actor
import net.bestia.worldgen.core.ActorType
import net.bestia.worldgen.core.EventKind
import net.bestia.zone.account.persistence.MasterRepository
import net.bestia.zone.chronicle.LivingChronicle
import net.bestia.zone.entity.observe.WorldTarget
import net.bestia.zone.persistence.afterCommit
import net.bestia.zone.quest.QuestService
import net.bestia.zone.quest.QuestStageDoneEvent
import net.bestia.zone.questgen.offer.QuestOffers
import net.bestia.zone.questgen.persistence.StoredQuestPlan
import net.bestia.zone.questgen.persistence.StoredQuestPlanRepository
import net.bestia.zone.questgen.plan.QuestPlan
import net.bestia.zone.questgen.seed.QuestSeed
import net.bestia.zone.townsfolk.ecs.TownsfolkIdentity
import org.springframework.context.event.EventListener
import org.springframework.data.repository.findByIdOrNull
import org.springframework.stereotype.Component

/**
 * The first master who decides what becomes of a hunted cult's faithful decides it for the world: sheltered, the
 * cult spreads again from their town; exposed, it is wiped out. The fact names the master, and the quest is over for
 * everybody else. The master still does the step their choice leads to; the hunters pay whoever gave the faithful
 * away. Runs inside the transaction of the step.
 */
@Component
class CultEndings(
  private val plans: StoredQuestPlanRepository,
  private val quests: QuestService,
  private val offers: QuestOffers,
  private val masters: MasterRepository,
  private val chronicle: LivingChronicle,
  private val rewards: QuestRewards,
) {

  @EventListener
  fun onStageDone(event: QuestStageDoneEvent) {
    if (event.wasLast) {
      payTheHunters(event)
    }
    val choice = event.choice ?: return
    val stored = plans.findByQuestId(event.questId)?.takeIf { it.plan.seed.kind == QuestSeed.Kind.CULT } ?: return
    val seed = stored.plan.seed
    val name = masters.findByIdOrNull(event.masterId)?.name ?: return
    val by = LivingChronicle.Doer(event.masterId, name)

    if (choice == SHELTER) {
      val town = faithfulTownOf(stored.plan) ?: return
      chronicle.record(EventKind.CULT_SPREAD, listOf(seed.subject, Actor(ActorType.SETTLEMENT, town)), by = by)
    } else {
      chronicle.record(EventKind.CULT_WIPED_OUT, listOf(seed.subject) + seed.others, by = by)
    }

    quests.supersede(event.questId, event.masterId, name)
    stored.state = StoredQuestPlan.State.ENDED
    afterCommit { offers.refresh() }
  }

  /** The town of the hunters pays whoever gave the faithful away, as it would pay for a stolen thing brought back. */
  private fun payTheHunters(event: QuestStageDoneEvent) {
    val plan = plans.findByQuestId(event.questId)?.plan?.takeIf { it.seed.kind == QuestSeed.Kind.CULT } ?: return
    if (EXPOSE !in quests.choicesOf(event.masterId, event.questId)) return
    val town = townOf(plan, EXPOSE_CULT) ?: return

    afterCommit { rewards.payReturn(event.masterId, town) }
  }

  private fun faithfulTownOf(plan: QuestPlan): Int? {
    return townOf(plan, MEET_FAITHFUL)
  }

  private fun townOf(plan: QuestPlan, pattern: String): Int? {
    val townsperson = plan.steps.firstOrNull { it.pattern == pattern }?.objective?.target?.takeIf { it.kind == WorldTarget.Kind.TOWNSFOLK }

    return townsperson?.key?.toLongOrNull()?.let(TownsfolkIdentity::settlementOf)
  }

  private companion object {
    /** The choices and steps of `quest-motifs.yml`. */
    const val SHELTER = "shelter"
    const val EXPOSE = "expose"
    const val MEET_FAITHFUL = "meet_faithful"
    const val EXPOSE_CULT = "expose_cult"
  }
}
