package net.bestia.account

enum class Authority {
  KILL,
  MAP_MOVE,
  ITEM,
  EXP,
  SPAWN,

  /**
   * Editing the terrain itself.
   *
   * Separate from [SPAWN] because the two differ in what they put at risk. A spawned mob can be killed; an
   * edited voxel becomes a persistent delta over the generated base, and the base cannot be restored under
   * it once the pipeline has moved on. Worth its own authority even while the only holder is a chat command.
   */
  TERRAIN,

  /** Pushing an arbitrary dialog to your own client, for checking dialog text and placeholders. */
  DIALOG,

  /**
   * Moving the world calendar.
   *
   * Everyone's, not the caller's: there is one clock and it drives the weather, the AI's day/night cycle and
   * every other player's sky. Separate from [TERRAIN] because the two are wrong in different directions - a
   * carve is a local, persistent edit, while this is a global, in-memory one that vanishes on restart.
   */
  WORLD_TIME,

  /**
   * Giving the caller's own master or active bestia every skill, without the points or levels they cost.
   * Separate from [EXP] because the grant is written to the database and stays.
   */
  SKILLS,

  /** Ending another account's game session. It may sign in again. */
  KICK,

  /** Keeping another account from signing in, for a while or for good. */
  BAN,

  /**
   * Being handed the GM test bestia when a master is created. Not [SPAWN], so a role that moderates but has no
   * use for a cheat creature can leave it out.
   */
  TEST_BESTIA,

  /**
   * Charting the whole world, or a disc of it, without a survey or a blank. Separate from [MAP_MOVE] because it
   * hands out an item - a chart that can be dropped, traded or copied like any other.
   */
  MAP_REVEAL,

  /** Reading and setting a Master's honor, and committing an act for them, to test the honor rules. */
  HONOR,

  /** Sending an announcement to every connected player. */
  ANNOUNCE,

  /**
   * Reading and changing the mana field, and later the world events it drives. Its own authority because the
   * field is hidden from players: knowing it is part of the game.
   */
  WORLD_EVENTS,

  /** Swearing the caller's master to an Order or freeing it, without the quest or the rite. */
  FACTIONS,

  /** Reading the bug reports players sent, and shadow-banning a sender whose reports are abuse. */
  BUG_REPORTS,

  /** Searching the game log and reading the numbers of the running world. */
  GAME_LOG,

  /** Calling, sending and dating the wandering companies of hand-written characters. */
  WANDERERS,

  /** Moving ground between the zone nodes of a cluster. */
  CLUSTER
}