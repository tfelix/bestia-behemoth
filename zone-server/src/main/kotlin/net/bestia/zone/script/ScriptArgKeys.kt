package net.bestia.zone.script

/**
 * Every key a client may put in a [ScriptArgs] bag.
 *
 * The client mirrors this in `bestia-client/src/Game/Script/script_arg_keys.gd`. Both sides spelling a key
 * from a constant is what a bag has instead of a typed message: a rename that reaches only one side then
 * shows up as a script refusing to run rather than as a value silently read as null.
 */
object ScriptArgKeys {

  /** Where the thing goes, in whole voxels. */
  const val POSITION = "position"

  /** Which way it faces, in radians. */
  const val YAW = "yaw"

  /** What was clicked, as a live ECS entity id. */
  const val TARGET_ENTITY_ID = "targetEntityId"

  /** What to do at something that offers several actions, such as `post` at a blackboard. Absent means open it. */
  const val ACTION = "action"

  /** A held or worn item to work on, as its player item id, such as the item an Essence Gem goes into. */
  const val TARGET_ITEM = "targetItem"

  const val QUEST_ID = "questId"

  /** A world quest plan, such as the one a grave lets a master join. */
  const val PLAN_ID = "planId"
  const val ITEM_ID = "itemId"
  const val PLAYER_BESTIA_ID = "playerBestiaId"
  const val RECIPE_ID = "recipeId"
  const val AMOUNT = "amount"
  const val COINS_EACH = "coinsEach"
  const val DAYS = "days"

  /** A blackboard commission: the settlement its goods or its issuer go to, its job time and its reward. */
  const val DESTINATION = "destination"
  const val JOB_MINUTES = "jobMinutes"
  const val REWARD = "reward"
  const val KIND = "kind"
  const val SPECIES_ID = "speciesId"
  const val LAIR_ID = "lairId"

  /** A master named in a request, such as the target of an outlaw bounty. */
  const val MASTER_NAME = "masterName"

  /** Which investment track of a Stronghold, by `StrongholdTrack` name. */
  const val TRACK = "track"

  /** A Stronghold watcher's kind, by its name, for the Stronghold window's watcher buttons. */
  const val WATCHER = "watcher"

  /** A town work, by its `TownWork` name. */
  const val WORK = "work"
}
