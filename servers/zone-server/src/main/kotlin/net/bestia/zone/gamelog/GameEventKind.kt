package net.bestia.zone.gamelog

/**
 * What can happen in the game. What `subject`, `amount` and `detail` of a [GameEvent] mean depends on it.
 *
 * @param logged false for what is only counted, because a row for each would drown the log
 */
enum class GameEventKind(val logged: Boolean = true) {
  SESSION_START,
  SESSION_END,
  /** The master was in the world on the game day `amount`. */
  SEEN(logged = false),
  /** `subject` species, `amount` its level. */
  KILL,
  /** `subject` species. One for each master who took part. */
  WORLD_BOSS_SLAIN,
  /** `subject` the species that killed the master, [BY_PLAYER] or [BY_WORLD]. */
  DEATH,
  /** `otherMasterId` the victim. */
  PLAYER_KILL,
  /** `otherMasterId` the victim, who carried the mark of an outlaw or thief. */
  OUTLAW_KILL,
  /** `amount` the level reached, `detail` the profession. */
  LEVEL_UP,
  /** `subject` skill, `amount` its new level, `detail` [SKILL_AT_MAX] at the highest one. */
  SKILL_LEARNED,
  /** `subject` species, `amount` its level. */
  CATCH,
  WORLD_BOSS_CAUGHT,
  /** `subject` species. */
  BESTIA_HATCHED,
  /** `subject` species. A bestia whose potential is graded perfect came to the master. */
  PERFECT_BESTIA,
  /** `subject` species, `amount` its level. */
  BESTIA_LOST,
  /** `amount` gained, or lost when negative; `cause` the slice that moved it, `detail` the function. */
  ITEM,
  /** `amount` made. */
  CRAFT,
  /** `subject` recipe. */
  RECIPE_DISCOVERED,
  /** `amount` the upgrade level reached. */
  ITEM_UPGRADED,
  /** `amount` N of a one in N chance. */
  RARE_DROP,
  /** The master holds something made by the crafter named in `detail`. */
  WORK_HELD(logged = false),
  /** `subject` the kind of structure. */
  STRUCTURE_BUILT,
  STRUCTURE_LOST,
  /** `subject` town, `detail` its name. */
  TOWN_FOUNDED,
  TOWN_FELL,
  /** `subject` settlement, `amount` coins given to its town works. */
  TOWN_DONATION,
  /** `subject` the town level reached, `detail` the town's name. */
  TOWN_GREW,
  /** `subject` guild, `detail` its name. */
  GUILD_FOUNDED,
  /** `subject` guild, `amount` level. */
  GUILD_LEVEL,
  /** `subject` guild, `detail` `<seed rank>/<stronghold name>`. */
  STRONGHOLD_FOUNDED,
  STRONGHOLD_CAPTURED,
  STRONGHOLD_LOST,
  /** `amount` metres walked. */
  TRAVELLED(logged = false),
  /** `amount` square metres nobody but the master itself had to survey before. */
  AREA_CHARTED,
  /** `subject` province, `detail` its name. */
  PROVINCE_ENTERED,
  PROVINCE_CHARTED,
  /** `subject` what it was found at, `cause` a [PlaceKind], `detail` its name. */
  PLACE_FOUND,
  /** `subject` cache, `cause` how rich it was. */
  CACHE_DUG,
  /** `subject` artifact, `detail` its name. */
  RELIC_FOUND,
  /** `subject` seed rank, `detail` its name. */
  EMPYRITE_SEED_FOUND,
  FACT_LEARNED(logged = false),
  STRONGBOX_FISHED,
  /** `amount` parcels at once. */
  PARCEL_DELIVERED,
  /** `otherMasterId` who lost. */
  CARD_MATCH_WON,
  RIFT_SEALED,
  RIFT_KINDLED,
  /** `subject` the Order. No master, because many gave for it. */
  TEMPLE_BUILT,
  CITADEL_BUILT,
  /** `detail` the name of the god. */
  GOD_REMEMBERED,
  /** `detail` the name of the house. */
  HOUSE_CLAIMED,
  /** `cause` the act, `amount` the honor the master has after it. */
  HONOR,
  /** `cause` the act. */
  THEFT,
  /** `detail` the command as typed. */
  GM_COMMAND;

  companion object {
    const val SKILL_AT_MAX = "MAX"
    const val BY_PLAYER = "PLAYER"
    const val BY_WORLD = "WORLD"
  }
}
