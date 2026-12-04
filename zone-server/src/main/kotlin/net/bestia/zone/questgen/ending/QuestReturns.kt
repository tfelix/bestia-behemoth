package net.bestia.zone.questgen.ending

import net.bestia.bnet.proto.OperationErrorProto.OpError
import net.bestia.worldgen.core.Actor
import net.bestia.worldgen.core.ActorType
import net.bestia.worldgen.core.EventKind
import net.bestia.zone.chronicle.LivingChronicle
import net.bestia.zone.item.container.InventoryService
import net.bestia.zone.quest.QuestService
import net.bestia.zone.questgen.persistence.StoredQuestPlan
import net.bestia.zone.questgen.persistence.StoredQuestPlanRepository
import net.bestia.zone.questgen.seed.QuestSeed
import net.bestia.zone.reliquary.Reliquaries
import net.bestia.zone.treasure.Relics
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional

/**
 * Takes an artifact back into the town that wants it, from whoever carries it: the winner of its race on the way
 * home, or anybody who bought, traded or stole it since. The quest core only counts: this source takes the goods,
 * as a blackboard does for a delivery. Off the tick.
 */
@Service
class QuestReturns(
  private val plans: StoredQuestPlanRepository,
  private val quests: QuestService,
  private val inventory: InventoryService,
  private val relics: Relics,
  private val chronicle: LivingChronicle,
  private val rewards: QuestRewards,
  private val reliquaries: Reliquaries,
) {

  /**
   * [relicCopy] goes into the town's temple box and the history says where the artifact rests now. A master on
   * the way home in its quest finishes the quest and is paid by its ending, see [QuestEndings]. Anybody else is
   * paid by the town at once, by the same rule.
   *
   * @return the refusal, or null when the artifact is home.
   */
  @Transactional
  fun handOver(master: LivingChronicle.Doer, relicCopy: Long, town: Int): OpError? {
    val artifact = relics.artifactOf(relicCopy) ?: return OpError.REQUEST_REFUSED
    if (relics.homeOf(artifact) != town || inventory.heldInstance(master.masterId, relicCopy) == null) {
      return OpError.REQUEST_REFUSED
    }

    val finishedItsQuest = countedOnTheWayHome(master, artifact)
    // From here the hand-over happens whole or the transaction rolls back.
    check(reliquaries.keep(master.masterId, relicCopy, town)) { "Relic copy $relicCopy left the bag while it was handed over" }
    chronicle.record(EventKind.ARTIFACT_ENSHRINED, listOf(Actor(ActorType.ARTIFACT, artifact), Actor(ActorType.SETTLEMENT, town)), by = master)
    if (!finishedItsQuest) {
      rewards.payReturn(master.masterId, town)
    }

    return null
  }

  /** True when [master] is at the bring step of the artifact's quest, which now counts. */
  private fun countedOnTheWayHome(master: LivingChronicle.Doer, artifact: Int): Boolean {
    return plans.findAllBySeedKindAndSubjectTypeAndSubjectIndex(QuestSeed.Kind.LOST_RELIC, ActorType.ARTIFACT, artifact)
      .filter { it.state == StoredQuestPlan.State.RUNNING }
      .any { stored ->
        val questId = stored.questId ?: return@any false
        val bring = stored.plan.bringStep ?: return@any false
        quests.advancePersonal(master.masterId, questId, bring.index, amount = 1) > 0
      }
  }
}
