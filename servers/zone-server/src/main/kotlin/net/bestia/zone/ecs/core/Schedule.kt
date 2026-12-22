package net.bestia.zone.ecs.core

/**
 * Declares how often a system runs. This is how a system gets a "dedicated
 * execution time": most run [EveryTick], while expensive ones can run e.g.
 * `EverySeconds(180f)` (once every three minutes) or [EveryTicks].
 */
sealed interface Schedule {
  /** Runs on every simulation tick. */
  data object EveryTick : Schedule

  /** Runs once every [n] ticks. */
  data class EveryTicks(val n: Int) : Schedule {
    init { require(n >= 1) { "EveryTicks requires n >= 1" } }
  }

  /**
   * Runs once roughly every [seconds] of simulated time. All systems start counting together, so give the
   * expensive ones of a period different [offsetSeconds], or they all fall on the same tick.
   */
  data class EverySeconds(val seconds: Float, val offsetSeconds: Float = 0f) : Schedule {
    init {
      require(seconds > 0f) { "EverySeconds requires seconds > 0" }
      require(offsetSeconds >= 0f && offsetSeconds < seconds) { "The offset must lie within the period" }
    }

    override fun toString(): String {
      return if (offsetSeconds == 0f) "EverySeconds(seconds=$seconds)" else "EverySeconds(seconds=$seconds, offset=$offsetSeconds)"
    }
  }
}
