package net.bestia.zone.place.ecs

/** Whose Stronghold grounds a point lies on. Implemented by `StrongholdGrounds`. */
fun interface StrongholdGroundsOwners {
  /** The guild owning the grounds at the position-unit point ([x], [y]), or null when there are none. */
  fun guildOwningGroundsAt(x: Long, y: Long): Long?
}
