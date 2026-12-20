package net.bestia.zone.pantheon

import net.bestia.zone.item.ecs.BagTakes
import net.bestia.zone.ecs.core.WorldView
import net.bestia.zone.entity.observe.WorldTarget
import net.bestia.zone.item.container.InventoryService
import net.bestia.zone.item.ecs.Inventory
import net.bestia.zone.persistence.afterCommit
import net.bestia.zone.quest.ObjectiveKind
import net.bestia.zone.quest.QuestService
import net.bestia.zone.quest.QuestStatus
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
 * Once a forgotten god's shrine stands again, the temples nearest it take offerings in the god's name: its own good,
 * handed to the priest. Each master is paid a share as at a temple, and the last offering ends the request, see
 * [ForgottenGodEnding]. Off the tick.
 */
@Service
class ForgottenGodOfferings(
  private val plans: StoredQuestPlanRepository,
  private val quests: QuestService,
  private val inventory: InventoryService,
  private val raised: RaisedIdols,
  private val ending: ForgottenGodEnding,
  private val rewards: QuestRewards,
  private val offers: QuestOffers,
  private val world: WorldView,
) {

  /** What the temple of a town still wants for the forgotten god [deity]. */
  data class Wanted(val deity: Int, val itemId: Long, val units: Int)

  /** @param remembered true when this was the last offering any of the temples wanted */
  data class Offered(val given: Int, val remembered: Boolean)

  /** @return null when no forgotten god wants an offering at the temple of [town] now */
  @Transactional(readOnly = true)
  fun wantedAt(town: Int): Wanted? {
    val (stored, index) = requestAt(town) ?: return null
    val objective = quests.objectivesOf(stored.questId ?: return null)[index]
    val itemId = objective.itemId?.takeIf { objective.remaining > 0 } ?: return null

    return Wanted(stored.plan.seed.subject.index, itemId, objective.remaining)
  }

  /**
   * [masterId] hands the priest of [town] all they carry of what the forgotten god still wants there. The master
   * joins the request if they had not.
   *
   * @return null when nothing is wanted here; given 0 when the master carries none of it
   */
  @Transactional
  fun offer(masterId: Long, masterEntityId: EntityId, town: Int): Offered? {
    val (stored, index) = requestAt(town) ?: return null
    val questId = stored.questId ?: return null
    if (masterId !in quests.holdersOf(questId) && quests.accept(masterId, questId) != null) return null
    val before = quests.viewFor(masterId, questId)?.objectives?.get(index) ?: return null
    val itemId = before.itemId ?: return null

    val units = minOf(heldOf(masterEntityId, itemId), before.required - before.progress)
    if (units <= 0 || !inventory.consumeAll(masterId, listOf(itemId to units))) return Offered(0, remembered = false)

    // Taken out of the bag, so from here the offering counts in full or the transaction rolls back.
    check(quests.advanceShared(questId, index, units, masterId) == units) { "Quest $questId did not take $units units" }
    val remembered = quests.viewFor(masterId, questId)?.status == QuestStatus.COMPLETED
    stored.state = if (remembered) StoredQuestPlan.State.ENDED else StoredQuestPlan.State.RUNNING
    if (remembered) {
      ending.remember(stored.plan.seed, questId)
    }

    val share = TempleShare(units, before.yours, before.required)
    afterCommit {
      world.post {
        BagTakes.take(this, masterEntityId, itemId, units)
        rewards.payTempleShare(this, masterEntityId, masterId, stored.plan, share)
      }
      offers.refresh()
    }

    return Offered(units, remembered)
  }

  /** The open request with an offering step at the temple of [town], once its shrine stands, and that step's index. */
  private fun requestAt(town: Int): Pair<StoredQuestPlan, Int>? {
    val temple = WorldTarget.idol(town)

    return plans.findAllByStateIn(OPEN)
      .filter { it.plan.seed.kind == QuestSeed.Kind.FORGOTTEN_GOD && it.questId != null }
      .filter { stored -> stored.plan.seed.shrine?.let(raised::isRaised) == true }
      .firstNotNullOfOrNull { stored ->
        val index = stored.plan.steps.indexOfFirst { it.objective.kind == ObjectiveKind.BRING && it.objective.target == temple }
        if (index >= 0) stored to index else null
      }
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
