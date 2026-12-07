package net.bestia.zone.pantheon

import net.bestia.zone.ecs.core.WorldView
import net.bestia.zone.geometry.Vec3L
import net.bestia.zone.item.container.InventoryService
import net.bestia.zone.item.ecs.Inventory
import net.bestia.zone.persistence.afterCommit
import net.bestia.zone.quest.QuestService
import net.bestia.zone.quest.QuestStatus
import net.bestia.zone.quest.QuestView
import net.bestia.zone.questgen.ending.QuestRewards
import net.bestia.zone.questgen.ending.QuestRewards.TempleShare
import net.bestia.zone.questgen.offer.QuestOffers
import net.bestia.zone.questgen.persistence.StoredQuestPlan
import net.bestia.zone.questgen.persistence.StoredQuestPlanRepository
import net.bestia.zone.questgen.seed.QuestSeed
import net.bestia.zone.util.EntityId
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional

/**
 * Takes what a ruin's fallen idol needs to stand again, laid down at the idol itself. Each master is paid a share as
 * at a temple; once all of it is there the idol stands for good and its god favours everyone who helped. Off the
 * tick.
 */
@Service
class IdolDeliveries(
  private val plans: StoredQuestPlanRepository,
  private val quests: QuestService,
  private val inventory: InventoryService,
  private val furnishings: TempleFurnishings,
  private val raising: IdolRaising,
  private val favours: TempleFavours,
  private val rewards: QuestRewards,
  private val offers: QuestOffers,
  private val world: WorldView,
) {

  /** What the idol still needs after a master laid down what they carry. */
  data class Laid(val given: Int, val raised: Boolean, val missing: List<Pair<Long, Int>>)

  /**
   * [masterId] lays down at the fallen idol standing at [idolAt] all they carry of what it still needs. The master
   * joins the request if they had not.
   *
   * @return null when nobody asks for this idol to be raised now
   */
  @Transactional
  fun layDown(masterId: Long, masterEntityId: EntityId, idolAt: Vec3L): Laid? {
    val stored = openRequests().firstOrNull { furnishings.idolOfRuin(it.plan.seed.subject.index)?.position == idolAt } ?: return null
    val questId = stored.questId ?: return null
    if (masterId !in quests.holdersOf(questId) && quests.accept(masterId, questId) != null) return null
    val before = quests.viewFor(masterId, questId) ?: return null

    val gives = before.objectives.withIndex().mapNotNull { (index, wanted) ->
      val itemId = wanted.itemId ?: return@mapNotNull null
      val units = minOf(heldOf(masterEntityId, itemId), wanted.required - wanted.progress)
      if (units > 0) Triple(index, itemId, units) else null
    }
    if (gives.isEmpty() || !inventory.consumeAll(masterId, gives.map { (_, itemId, units) -> itemId to units })) {
      return Laid(0, raised = false, missingOf(before))
    }

    // Taken out of the bag, so from here the goods count in full or the transaction rolls back.
    gives.forEach { (index, _, units) ->
      check(quests.advanceShared(questId, index, units, masterId) == units) { "Quest $questId did not take $units units" }
    }
    val after = quests.viewFor(masterId, questId) ?: return null
    val raised = after.status == QuestStatus.COMPLETED
    settle(stored, questId, raised)

    val given = gives.sumOf { it.third }
    val share = TempleShare(given, before.objectives.sumOf { it.yours }, before.objectives.sumOf { it.required })
    afterCommit {
      world.post {
        gives.forEach { (_, itemId, units) -> get(masterEntityId, Inventory::class)?.takeAcrossPiles(itemId, units) }
        rewards.payTempleShare(this, masterEntityId, masterId, stored.plan, share)
      }
      offers.refresh()
    }

    return Laid(given, raised, missingOf(after))
  }

  private fun settle(stored: StoredQuestPlan, questId: Long, raised: Boolean) {
    if (!raised) {
      // The request must not come down while masters work on it.
      stored.state = StoredQuestPlan.State.RUNNING
      return
    }

    val ruin = stored.plan.seed.subject.index
    stored.state = StoredQuestPlan.State.ENDED
    favours.grant(quests.contributorsOf(questId), ruin)
    raising.raise(ruin)
  }

  private fun openRequests(): List<StoredQuestPlan> {
    return plans.findAllByStateIn(OPEN).filter { it.plan.seed.kind == QuestSeed.Kind.IDOL_RESTORE && it.questId != null }
  }

  private fun missingOf(view: QuestView): List<Pair<Long, Int>> {
    return view.objectives.mapNotNull { wanted -> wanted.itemId?.let { it to (wanted.required - wanted.progress) } }
  }

  private fun heldOf(masterEntityId: EntityId, itemId: Long): Int {
    return world.read {
      get(masterEntityId, Inventory::class)?.getItems().orEmpty().filter { it.itemId == itemId && it.isStackable }.sumOf { it.amount }
    }
  }

  private companion object {
    val OPEN = setOf(StoredQuestPlan.State.OFFERED, StoredQuestPlan.State.RUNNING)
  }
}
