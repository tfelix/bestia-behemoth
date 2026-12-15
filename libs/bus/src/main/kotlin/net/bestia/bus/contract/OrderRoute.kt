package net.bestia.bus.contract

/**
 * A carrier's route between two chest places: [toGuildStorage] instead of [toPlaceId] for the guild's storage.
 * [carry] names at most 8 item ids, empty for everything but food and bandages. It brings back enough
 * [keepItemId] to keep [keepAmount] of it at the start. [leaveWhen] is FULL_LOAD or ANY.
 */
data class OrderRoute(
  val fromPlaceId: Long? = null,
  val toPlaceId: Long? = null,
  val toGuildStorage: Boolean = false,
  val carry: List<Long> = emptyList(),
  val keepItemId: Long? = null,
  val keepAmount: Int = 0,
  val leaveWhen: String = "FULL_LOAD",
)
