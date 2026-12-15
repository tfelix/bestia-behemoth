package net.bestia.zone.quest

enum class ObjectiveScope {
  /** Everyone who accepted works towards one counter, kept on the quest. */
  SHARED,

  /** Each master counts on its own, in its log entry. */
  PERSONAL,

  /**
   * Counted in each log entry like a personal one, but a count for one master counts for every guild-mate on the
   * quest. Only masters in a guild may accept such a quest.
   */
  GUILD,
}
