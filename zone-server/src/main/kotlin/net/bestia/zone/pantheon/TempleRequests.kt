package net.bestia.zone.pantheon

import net.bestia.worldgen.core.ActorType
import net.bestia.zone.ecs.core.WorldView
import net.bestia.zone.persistence.afterCommit
import net.bestia.zone.quest.QuestService
import net.bestia.zone.quest.QuestStatus
import net.bestia.zone.questgen.board.TempleWork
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
 * The temples that ask for their god's good now, and what work counted towards a request does: the priests get
 * what it is worth, the master is paid a share, and once the request is full the god favours everyone who helped.
 * A priest also counts deeds in place of goods. Off the tick.
 */
@Service
class TempleRequests(
  private val plans: StoredQuestPlanRepository,
  private val offers: QuestOffers,
  private val quests: QuestService,
  private val temples: TempleStocks,
  private val favours: TempleFavours,
  private val rewards: QuestRewards,
  private val world: WorldView,
  private val offerings: TempleOfferings,
) : TempleWork {

  /** The towns whose temple asks for its good now. */
  @Transactional(readOnly = true)
  fun openTowns(): Set<Int> {
    return plans.findAllByStateIn(OPEN)
      .filter { it.plan.seed.kind == QuestSeed.Kind.TEMPLE_NEED && it.questId != null }
      .map { it.plan.seed.subject.index }
      .toSet()
  }

  /** How many units the open request of [town] still wants. */
  @Transactional(readOnly = true)
  fun stillWanted(town: Int): Int {
    val questId = openOf(town)?.questId ?: return 0

    return quests.objectivesOf(questId).singleOrNull()?.remaining ?: 0
  }

  /** The request [town]'s temple has on the boards now, or null when it asks for nothing. */
  @Transactional(readOnly = true)
  fun openOf(town: Int): StoredQuestPlan? {
    return plans.findAllBySeedKindAndSubjectTypeAndSubjectIndex(QuestSeed.Kind.TEMPLE_NEED, ActorType.SETTLEMENT, town)
      .firstOrNull { it.questId != null && it.state in OPEN }
  }

  /**
   * Counts a deed of [masterId] as [units] of the good [town]'s temple asks for. The master joins the request
   * if they had not; the board is only one way to help.
   *
   * @return the units counted: none when the temple asks for nothing now, never more than it still wants
   */
  @Transactional
  fun countDeed(masterId: Long, masterEntityId: EntityId, town: Int, units: Int): Int {
    val stored = openOf(town) ?: return 0
    val questId = stored.questId ?: return 0
    if (masterId !in quests.holdersOf(questId) && quests.accept(masterId, questId) != null) return 0

    val givenBefore = quests.viewFor(masterId, questId)?.objectives?.single()?.yours ?: 0
    val counted = quests.advanceShared(questId, objectiveIndex = 0, amount = units, byMasterId = masterId)
    if (counted == 0) return 0
    val after = quests.viewFor(masterId, questId) ?: return counted
    val share = TempleShare(counted, givenBefore, after.objectives.single().required)
    record(stored, masterId, masterEntityId, share, complete = after.status == QuestStatus.COMPLETED)
    afterCommit { offers.refresh() }

    return counted
  }

  /** Arrows and remedies have no market, so a temple prices its good as the feast contest does. */
  override fun worthOf(itemId: Long): Long {
    return offerings.worthOf(itemId)
  }

  @Transactional
  override fun record(stored: StoredQuestPlan, masterId: Long, masterEntityId: EntityId, share: TempleShare, complete: Boolean) {
    val town = stored.plan.seed.subject.index
    val questId = requireNotNull(stored.questId) { "Temple request ${stored.id} counted work but is no quest" }
    temples.fill(town, share.given)
    if (complete) {
      stored.state = StoredQuestPlan.State.ENDED
      favours.grant(quests.contributorsOf(questId), town)
    } else {
      // The work lifts the stock above where the temple asks, and the request must not come down before it is full.
      stored.state = StoredQuestPlan.State.RUNNING
    }

    afterCommit { world.post { rewards.payTempleShare(this, masterEntityId, masterId, stored.plan, share) } }
  }

  private companion object {
    val OPEN = setOf(StoredQuestPlan.State.OFFERED, StoredQuestPlan.State.RUNNING)
  }
}
