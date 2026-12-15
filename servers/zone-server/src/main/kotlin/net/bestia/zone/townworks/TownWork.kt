package net.bestia.zone.townworks

/** A one-time project a town lists for its visitors to fund. The name is stored and sent to the client. */
enum class TownWork {
  /** One post office level more, and cheaper freight from there. */
  POST_OFFICE_UPGRADE,

  /** A player village's gold toward becoming a Town; its buildings must be worth the points too. */
  TOWN_LEVEL,

  /** A player town's gold toward becoming a City, listed once it is funded as a Town. */
  CITY_LEVEL,
}
