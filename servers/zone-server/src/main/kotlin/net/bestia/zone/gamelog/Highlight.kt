package net.bestia.zone.gamelog

/**
 * What only the first master, or the first guild, of a world can do, once for each subject.
 *
 * @param ofGuild the owner is a guild, not a master
 */
enum class Highlight(val ofGuild: Boolean = false) {
  WORLD_BOSS_SLAIN,
  WORLD_BOSS_CAUGHT,
  SPECIES_SLAIN,
  LEVEL_REACHED,
  PROFESSION_LEVEL_REACHED,
  SKILL_MASTERED,
  PROVINCE_ENTERED,
  PROVINCE_CHARTED,
  RUIN_FOUND,
  GRAVE_FOUND,
  BATTLEFIELD_FOUND,
  CACHE_DUG,
  SPLENDID_CACHE_DUG,
  RELIC_FOUND,
  EMPYRITE_SEED_FOUND,
  BUILDING_RAISED,
  /** One for each town. Ends when the town falls. */
  TOWN_FOUNDED,
  TOWN_GREW,
  GUILD_FOUNDED(ofGuild = true),
  /** One for each time a guild took a Stronghold. Ends when it loses it. */
  STRONGHOLD_HELD(ofGuild = true),
  SPECIES_CAUGHT,
  BESTIA_BRED,
  PERFECT_BESTIA,
  RECIPE_DISCOVERED,
  STRONGBOX_FISHED,
  TEMPLE_BUILT,
  CITADEL_BUILT,
  GOD_REMEMBERED,
  HOUSE_CLAIMED,
}
