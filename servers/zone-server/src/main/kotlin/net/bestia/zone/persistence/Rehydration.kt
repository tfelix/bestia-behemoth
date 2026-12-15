package net.bestia.zone.persistence

import net.bestia.zone.ecs.core.World

/** Saved entities that were read from the database and wait to be put into a world. */
fun interface Rehydration {

  /** Asks the database nothing, so it may run on the tick. */
  fun into(world: World)

  companion object {
    val NOTHING = Rehydration { }
  }
}
