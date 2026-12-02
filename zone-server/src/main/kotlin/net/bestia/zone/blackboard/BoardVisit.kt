package net.bestia.zone.blackboard

import net.bestia.zone.economy.SharedPurse
import net.bestia.zone.geometry.Vec3L
import net.bestia.zone.quest.QuestWorker
import net.bestia.zone.util.EntityId

/** Who stands at which board, read on the tick so the database work after it needs no world. */
data class BoardVisit(
  val accountId: Long,
  val masterId: Long,
  /** The master in the world, or [NOT_IN_WORLD] when only one of its bestias is. */
  val masterEntityId: EntityId,
  val masterName: String,
  val boardEntityId: EntityId,
  val placeName: String,
  /** Where the board stands, for the world events it posts. */
  val boardAt: Vec3L? = null,
  /** The settlement the board stands in: the broker of what is signed here. Null for a board out in the wilds. */
  val settlement: Int? = null,
  /** The bestia at the board, working for its master in its own name; null when the master stands there. */
  val worker: QuestWorker? = null,
  /** Who stands at the board: the master, or its working bestia. Goods come from and go to its bag. */
  val actorEntityId: EntityId = masterEntityId,
) {

  /** Whose coins pay and earn: the worker's bag first and its master's after it. */
  val purse: SharedPurse.Owner
    get() = SharedPurse.Owner(masterId, worker?.playerBestiaId, actorEntityId.takeIf { worker != null })

  companion object {
    const val NOT_IN_WORLD = -1L
  }
}
