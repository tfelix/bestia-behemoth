package net.bestia.zone.world

/**
 * Holds back the birth of the next world until no node still runs the ended one. Such a node would write the
 * old world's state into the new world's tables.
 */
fun interface EndedWorldGate {

  /** @throws IllegalStateException when a node keeps running; the boot fails and is tried again */
  fun awaitNoNodeRunsTheEndedWorld()

  companion object {
    /** One zone per database: nobody else can run it. */
    val OPEN = EndedWorldGate { }
  }
}
