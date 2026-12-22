package net.bestia.zone.ai.core.goal

import net.bestia.zone.ai.core.precondition.Precondition
import net.bestia.zone.ai.core.state.StateKey
import net.bestia.zone.ai.core.state.WorldState

/**
 * Something an agent wants to be true about the world.
 *
 * Two concerns that the original blueprint conflated are separated here:
 *  - [availability]: should the agent even *consider* this goal right now?
 *  - [desiredState]: what does *success* look like? This is a conjunction of
 *    [Precondition]s that the planner searches to satisfy, and it doubles as the
 *    A* goal test and heuristic source.
 *
 * [priority] is a small declarative formula (see the [priority] DSL) rather than a bare number, and
 * all priority math is done in floating point, fixing the integer-division truncation in the
 * original.
 */
class Goal(
  val name: String,
  val priority: Priority,
  val availability: Precondition,
  val desiredState: List<Precondition>,
  /** The facts a plan for this goal is tied to: once one of them changes, the plan is made anew. */
  val replanOn: Set<StateKey<*>> = emptySet(),
) {

  fun isAvailable(state: WorldState): Boolean = availability.isSatisfied(state)

  /** True once every desired condition holds — the A* goal test. */
  fun isSatisfiedBy(state: WorldState): Boolean = desiredState.all { it.isSatisfied(state) }

  /** Whether a plan made in [planned] no longer fits what is known [now]. */
  fun isOutdated(planned: WorldState, now: WorldState): Boolean {
    return replanOn.any { planned.get(it) != now.get(it) }
  }

  /**
   * Admissible-ish A* heuristic: the number of desired conditions not yet
   * satisfied. It never over-counts the remaining conditions, which keeps the
   * search well-behaved (each action satisfies at most a handful of conditions).
   */
  fun heuristic(state: WorldState): Int = desiredState.count { !it.isSatisfied(state) }

  /** Dynamic priority for the current [state] — see [Priority.evaluate]. */
  fun evaluatePriority(state: WorldState): Float = priority.evaluate(state)

  /** A copy of this goal with its priority's base value overridden, e.g. per-archetype tuning. */
  fun withBasePriority(base: Float): Goal =
    Goal(name, Priority(base, priority.combine, priority.considerations), availability, desiredState, replanOn)

  /** This goal, available only while [gate] holds as well. */
  fun onlyWhen(gate: Precondition): Goal {
    val gated = Precondition { s -> availability.isSatisfied(s) && gate.isSatisfied(s) }

    return Goal(name, priority, gated, desiredState, replanOn)
  }

  override fun toString(): String = name
}
