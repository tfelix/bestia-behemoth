package net.bestia.zone.questgen.ending

import net.bestia.bnet.proto.OperationErrorProto.OpError
import net.bestia.worldgen.core.ActorType
import net.bestia.zone.entity.observe.WorldTarget
import net.bestia.zone.heirloom.HeirloomItems
import net.bestia.zone.item.container.InventoryService
import net.bestia.zone.quest.ObjectiveKind
import net.bestia.zone.quest.QuestService
import net.bestia.zone.questgen.persistence.StoredQuestPlan
import net.bestia.zone.questgen.persistence.StoredQuestPlanRepository
import net.bestia.zone.questgen.seed.QuestSeed
import net.bestia.zone.townsfolk.ecs.TownsfolkIdentity
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional

/**
 * A family takes back what its soldier carried, from the master who looks for it for them. The last step counts and
 * the family keeps the copy. The quest pays by its ending, see [QuestEndings]. Off the tick.
 */
@Service
class HeirloomReturns(
  private val plans: StoredQuestPlanRepository,
  private val quests: QuestService,
  private val inventory: InventoryService,
  private val items: HeirloomItems,
) {

  /** @return the refusal, or null when the heirloom is home */
  @Transactional
  fun handOver(masterId: Long, heirloomCopy: Long, head: Long): OpError? {
    val (site, order) = items.remainsOf(heirloomCopy) ?: return OpError.REQUEST_REFUSED
    val stored = familyPlanOf(head, QuestSeed.Fallen(site, order)) ?: return OpError.REQUEST_REFUSED
    val questId = stored.questId ?: return OpError.REQUEST_REFUSED
    val bring = stored.plan.steps.indexOfFirst { it.objective.kind == ObjectiveKind.BRING }
    if (inventory.heldInstance(masterId, heirloomCopy) == null) {
      return OpError.REQUEST_REFUSED
    }
    if (quests.advancePersonal(masterId, questId, bring, amount = 1) == 0) {
      return OpError.REQUEST_REFUSED
    }

    // From here the hand-over happens whole or the transaction rolls back.
    check(inventory.destroyInstance(masterId, heirloomCopy)) { "Heirloom copy $heirloomCopy left the bag while it was handed over" }

    return null
  }

  private fun familyPlanOf(head: Long, fallen: QuestSeed.Fallen): StoredQuestPlan? {
    return plans.findAllBySeedKindAndSubjectTypeAndSubjectIndex(QuestSeed.Kind.HEIRLOOM, ActorType.SETTLEMENT, TownsfolkIdentity.settlementOf(head))
      .firstOrNull { it.plan.seed.fallen == fallen && it.plan.startsAt == WorldTarget.townsfolk(head) && it.state == StoredQuestPlan.State.RUNNING }
  }
}
