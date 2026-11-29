package net.bestia.zone.ai.profile

/**
 * A carrier's route: goods from the chest place [fromPlaceId] to the chest place [toPlaceId], or into the guild's
 * storage. [carry] names what it takes, empty for everything but food and bandages. On the way back it brings enough
 * [keepItemId] to keep [keepAmount] of it at the start.
 */
data class TransportRoute(
  val fromPlaceId: Long? = null,
  val toPlaceId: Long? = null,
  val toGuildStorage: Boolean = false,
  val carry: List<Long> = emptyList(),
  val keepItemId: Long? = null,
  val keepAmount: Int = 0,
  val leaveWhen: LeaveWhen = LeaveWhen.FULL_LOAD,
) {

  enum class LeaveWhen { FULL_LOAD, ANY }

  /** Both ends named. */
  val isSet: Boolean
    get() {
      return fromPlaceId != null && (toPlaceId != null || toGuildStorage)
    }

  val isValid: Boolean
    get() {
      val oneEnd = !(toGuildStorage && toPlaceId != null)
      val keepFits = if (keepItemId == null) keepAmount == 0 else keepAmount in 1..MAX_KEEP

      return carry.size <= MAX_ITEMS && oneEnd && keepFits
    }

  companion object {
    const val MAX_ITEMS = 8
    const val MAX_KEEP = 999

    /** Longer routes are a journey across the map, not a carrier's daily round. */
    const val MAX_TILES = 512L
  }
}
