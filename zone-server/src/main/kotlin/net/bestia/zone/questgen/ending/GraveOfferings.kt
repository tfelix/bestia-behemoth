package net.bestia.zone.questgen.ending

import net.bestia.zone.entity.observe.WorldTarget
import net.bestia.zone.item.container.InventoryService
import net.bestia.zone.quest.ObjectiveKind
import net.bestia.zone.quest.QuestService
import net.bestia.zone.questgen.persistence.StoredQuestPlan.State
import net.bestia.zone.questgen.persistence.StoredQuestPlanRepository
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional

/**
 * A master lays something from the bag on a named grave when a quest asks for it: an offering to let an oath go, or
 * the rubbing that claims an old house. It counts only for a grave their quest leads them to now; a grave read on
 * the way costs nothing. Off the tick.
 */
@Service
class GraveOfferings(
  private val plans: StoredQuestPlanRepository,
  private val quests: QuestService,
  private val inventory: InventoryService,
) {

  /** @return true when an offering from the bag of [masterId] was laid on [grave] */
  @Transactional
  fun lay(masterId: Long, grave: WorldTarget): Boolean {
    for (stored in plans.findAllByState(State.RUNNING)) {
      val questId = stored.questId ?: continue
      val step = stored.plan.steps.indexOfFirst { it.objective.kind == ObjectiveKind.BRING && it.objective.target == grave }
      val offering = stored.plan.steps.getOrNull(step)?.objective?.itemId ?: continue
      if (inventory.freeAmount(masterId, null, offering) < 1) {
        continue
      }
      if (quests.advancePersonal(masterId, questId, step, amount = 1) == 0) {
        continue
      }
      // From here the offering is laid whole or the transaction rolls back.
      check(inventory.consumeAll(masterId, listOf(offering to 1))) { "Offering $offering left the bag of $masterId while it was laid" }

      return true
    }

    return false
  }
}
