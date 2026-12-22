package net.bestia.zone.gamelog

/**
 * Where the game says what happened. Read by GMs who follow up a hacked account, counted for the recap of the world.
 */
interface GameLog {
  /** Safe on the tick: the event is written within about a second. A crash loses what was not written yet. */
  fun record(event: GameEvent)

  /** Writes [events] in the caller's transaction, so the log holds them exactly when the change itself does. */
  fun recordWithin(events: List<GameEvent>)

  companion object {
    /** For a caller built by hand in a test. */
    val SILENT = object : GameLog {
      override fun record(event: GameEvent) {}

      override fun recordWithin(events: List<GameEvent>) {}
    }
  }
}
