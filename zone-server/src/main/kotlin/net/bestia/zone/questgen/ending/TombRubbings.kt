package net.bestia.zone.questgen.ending

import net.bestia.zone.item.container.InventoryService
import net.bestia.zone.quest.QuestStageDoneEvent
import net.bestia.zone.questgen.QuestgenConfig
import net.bestia.zone.questgen.persistence.StoredQuestPlanRepository
import net.bestia.zone.questgen.seed.QuestSeed
import org.springframework.context.event.EventListener
import org.springframework.stereotype.Component

/**
 * A guild member who reads the tomb of an old house's founder takes a rubbing of it, to have it blessed and lay it
 * back. Every guild-mate in the quest gets one, as the step counts for all of them. Runs inside the transaction that
 * counted the step.
 */
@Component
class TombRubbings(
  private val plans: StoredQuestPlanRepository,
  private val inventory: InventoryService,
  private val config: QuestgenConfig,
) {

  @EventListener
  fun onStageDone(event: QuestStageDoneEvent) {
    val plan = plans.findByQuestId(event.questId)?.plan?.takeIf { it.seed.kind == QuestSeed.Kind.HOUSE_CLAIM } ?: return
    val rubbed = plan.steps.any { it.objective.stage == event.stage && it.pattern == RUB_STEP }
    if (rubbed) {
      inventory.addItem(event.masterId, config.tombRubbing, 1)
    }
  }

  private companion object {
    /** The step of `quest-steps.yml` at the founder's tomb. */
    const val RUB_STEP = "rub_founder_tomb"
  }
}
