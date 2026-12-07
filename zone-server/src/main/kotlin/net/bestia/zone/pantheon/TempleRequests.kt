package net.bestia.zone.pantheon

import net.bestia.zone.ecs.core.WorldView
import net.bestia.zone.persistence.afterCommit
import net.bestia.zone.quest.QuestService
import net.bestia.zone.questgen.board.TempleWork
import net.bestia.zone.questgen.ending.QuestRewards
import net.bestia.zone.questgen.ending.QuestRewards.TempleShare
import net.bestia.zone.questgen.persistence.StoredQuestPlan
import net.bestia.zone.util.EntityId
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional

/**
 * What work counted towards a temple's request does: the priests get what it is worth, the master is paid a
 * share, and once the request is full the god favours everyone who helped. Off the tick.
 */
@Service
class TempleRequests(
  private val quests: QuestService,
  private val temples: TempleStocks,
  private val favours: TempleFavours,
  private val rewards: QuestRewards,
  private val world: WorldView,
  private val offerings: TempleOfferings,
) : TempleWork {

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
}
