package net.bestia.zone.casting

import org.springframework.boot.context.properties.ConfigurationProperties

/**
 * Bounds on what one skill script may do to the world.
 *
 * A script resolves on the tick thread between two ticks (see [SkillExecutionService]), so the cost it
 * imposes is tick time. These are the two ceilings on that.
 *
 * @property worldOpsPerCast world operations one cast may spend, so this bounds how long a cast holds the tick. It
 *   has to cover the widest honest cast: several operations for each of [maxQueryResults] bodies, once per jump of
 *   a chain.
 * @property maxQueryResults bodies one area skill reaches, the nearest first, and what any other query may answer
 *   with before it is refused. Large enough for a full party with every bestia it owns.
 * @property maxMillisPerCast CPU time one cast may take, checked when an operation is charged. It catches a
 *   script looping *between* operations; it cannot interrupt one already running, so it is a runaway guard
 *   rather than the bound. [worldOpsPerCast] is what pins behaviour, and what a test should assert against.
 */
@ConfigurationProperties("skill")
data class SkillExecutionConfig(
  val worldOpsPerCast: Int = 2048,
  val maxQueryResults: Int = 128,
  val maxMillisPerCast: Long = 250,
) {

  init {
    require(worldOpsPerCast > 0) { "worldOpsPerCast must be > 0, was $worldOpsPerCast" }
    require(maxMillisPerCast > 0) { "maxMillisPerCast must be > 0, was $maxMillisPerCast" }
    require(maxQueryResults in 1 until worldOpsPerCast) {
      "maxQueryResults ($maxQueryResults) must be in 1..${worldOpsPerCast - 1}: a query is charged per " +
        "result, so at or above worldOpsPerCast the op budget always trips first and the cap is dead"
    }
  }
}
