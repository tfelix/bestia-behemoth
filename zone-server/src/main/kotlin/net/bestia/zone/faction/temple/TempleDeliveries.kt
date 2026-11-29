package net.bestia.zone.faction.temple

import net.bestia.zone.item.container.InventoryService
import net.bestia.zone.quest.QuestService
import net.bestia.zone.quest.QuestStatus
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional

/** A member hands over materials for a temple phase. Off the tick, one transaction per hand-over. */
@Service
class TempleDeliveries(
  private val quests: QuestService,
  private val inventory: InventoryService,
) {

  /** What one hand-over moved, item id to units, and whether it completed the phase. */
  data class Delivery(val given: Map<Long, Int>, val phaseComplete: Boolean)

  /** [carried] is what the member holds loose of each item. Null when the phase wanted none of it. */
  @Transactional
  fun deliver(masterId: Long, questId: Long, carried: Map<Long, Int>): Delivery? {
    // Shared progress is counted per log entry, so a giver takes the quest on the first hand-over.
    if (quests.viewFor(masterId, questId) == null && quests.accept(masterId, questId) != null) {
      return null
    }
    val view = quests.viewFor(masterId, questId) ?: return null

    val given = HashMap<Long, Int>()
    view.objectives.forEachIndexed { index, objective ->
      val itemId = objective.itemId ?: return@forEachIndexed
      val units = minOf(objective.required - objective.progress, carried[itemId] ?: 0)
      if (units <= 0 || !inventory.consumeAll(masterId, listOf(itemId to units))) {
        return@forEachIndexed
      }
      check(quests.advanceShared(questId, index, units, masterId) == units) { "Quest $questId did not take $units of $itemId" }
      given[itemId] = units
    }
    if (given.isEmpty()) {
      return null
    }

    return Delivery(given, quests.viewFor(masterId, questId)?.status == QuestStatus.COMPLETED)
  }
}
