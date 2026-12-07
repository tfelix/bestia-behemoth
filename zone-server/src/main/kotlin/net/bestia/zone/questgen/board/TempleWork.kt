package net.bestia.zone.questgen.board

import net.bestia.zone.questgen.ending.QuestRewards.TempleShare
import net.bestia.zone.questgen.persistence.StoredQuestPlan
import net.bestia.zone.util.EntityId

/** What a temple does with a request on the boards. The temples stand above the quests, so they answer through this. */
interface TempleWork {

  /** What a temple pays for a unit of [itemId]. */
  fun worthOf(itemId: Long): Long

  /** [share] of the request [stored] was just counted for [masterId]. Joins the caller's transaction. */
  fun record(stored: StoredQuestPlan, masterId: Long, masterEntityId: EntityId, share: TempleShare, complete: Boolean)
}
