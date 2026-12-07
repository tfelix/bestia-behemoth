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
 * everybody else. The master still does the step their choice leads to. Runs inside the transaction of the choice.
 */
@Component
class CultEndings(
  private val plans: StoredQuestPlanRepository,
  private val quests: QuestService,
  private val offers: QuestOffers,
  private val masters: MasterRepository,
  private val chronicle: LivingChronicle,
) {

  @EventListener
  fun onStageDone(event: QuestStageDoneEvent) {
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

  private fun faithfulTownOf(plan: QuestPlan): Int? {
    val faithful = plan.steps.firstOrNull { it.pattern == MEET_FAITHFUL }?.objective?.target?.takeIf { it.kind == WorldTarget.Kind.TOWNSFOLK }

    return faithful?.key?.toLongOrNull()?.let(TownsfolkIdentity::settlementOf)
  }

  private companion object {
    /** The choice and the step of `quest-motifs.yml` that keep the faithful's secret. */
    const val SHELTER = "shelter"
    const val MEET_FAITHFUL = "meet_faithful"
  }
}
