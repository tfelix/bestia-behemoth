package net.bestia.zone.blackboard

import net.bestia.zone.geometry.Vec3L
import net.bestia.zone.util.EntityId

/** Who stands at which board, read on the tick so the database work after it needs no world. */
data class BoardVisit(
  val accountId: Long,
  val masterId: Long,
  val masterEntityId: EntityId,
  val masterName: String,
  val boardEntityId: EntityId,
  val placeName: String,
  /** Where the board stands, for the world events it posts. */
  val boardAt: Vec3L? = null,
  /** The settlement the board stands in: the broker of what is signed here. Null for a board out in the wilds. */
  val settlement: Int? = null,
)
