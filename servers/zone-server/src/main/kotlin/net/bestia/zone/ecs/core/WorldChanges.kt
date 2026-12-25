package net.bestia.zone.ecs.core

/**
 * Counts how often each thread changed the world through a [WorldView]. Whoever wants to run a piece of work again
 * after a failure sees here whether its first run already left something behind.
 */
object WorldChanges {
  private val changes = ThreadLocal.withInitial { 0L }

  fun ofThisThread(): Long {
    return changes.get()
  }

  internal fun record() {
    changes.set(changes.get() + 1)
  }
}
