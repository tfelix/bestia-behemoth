package net.bestia.zone.gamelog

import net.bestia.zone.geometry.Vec3L

/**
 * One thing that happened in the game. Nothing about the real person behind a master belongs in here: no address,
 * no chat, no mail address.
 *
 * @param at where it happened; without it, where the master was seen last
 */
data class GameEvent(
  val kind: GameEventKind,
  val masterId: Long?,
  val otherMasterId: Long? = null,
  val subject: String? = null,
  val itemId: Long? = null,
  val itemInstanceId: Long? = null,
  val amount: Long = 1,
  val cause: String? = null,
  val detail: String? = null,
  val at: Vec3L? = null,
)
