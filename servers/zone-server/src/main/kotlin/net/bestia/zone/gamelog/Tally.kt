package net.bestia.zone.gamelog

/**
 * What is counted for the whole life of a world, by who did it and mostly by a subject. The log itself is only kept
 * for weeks, so the recap reads these.
 *
 * @param highest keeps the highest amount instead of adding them up
 * @param ofGuild the owner is a guild, not a master
 */
enum class Tally(val highest: Boolean = false, val ofGuild: Boolean = false) {
  KILLS,
  DEATHS,
  PLAYER_KILLS,
  OUTLAWS_KILLED,
  LEVEL(highest = true),
  PROFESSION(highest = true),
  SKILL(highest = true),
  METRES_WALKED,
  SQUARE_METRES_CHARTED,
  FACTS_LEARNED,
  CACHES_DUG,
  BUILDINGS,
  TOWN_COINS,
  CAUGHT,
  BESTIA_LOST(highest = true),
  RARE_DROP(highest = true),
  UPGRADE(highest = true),
  CRAFTED,
  /** Subject is a master who held a work of the owner. */
  WORKS_HELD_BY(highest = true),
  PARCELS,
  CARD_WINS,
  RIFTS_SEALED,
  RIFTS_KINDLED,
  HONOR(highest = true),
  INFAMY(highest = true),
  THEFTS,
  LAST_SEEN(highest = true),
  GUILD_LEVEL(highest = true, ofGuild = true),
  STRONGHOLDS_TAKEN(ofGuild = true),
}
