package net.bestia.zone.battle.ecs.attack

import net.bestia.zone.ecs.core.Component

/**
 * How long until this entity may swing again. Armed by `AttackExecutionService` on a swing that resolved and
 * counted down by [AttackSystem]; zero and below means ready, and so does having no component at all.
 *
 * It outlives its zero by [IDLE_SECONDS]. An order and the AI may drive one body in the same tick, and a
 * component added for the first swing would only show at the end of the tick, after the second.
 *
 * Server-side bookkeeping only - deliberately not [net.bestia.zone.sync.Dirtyable].
 */
class AttackDelay(
  var remainingSeconds: Float = 0f
) : Component {

  val isReady: Boolean
    get() {
      return remainingSeconds <= 0f
    }

  /** Ready for so long that its entity has stopped fighting. */
  val isIdle: Boolean
    get() {
      return remainingSeconds <= -IDLE_SECONDS
    }

  /** A sliver left over by rounding counts as ready, or the swing would wait a whole tick for it. */
  fun countDown(seconds: Float) {
    val left = remainingSeconds - seconds
    remainingSeconds = if (left > 0f && left < READY_TOLERANCE_SECONDS) 0f else left
  }

  companion object {
    const val IDLE_SECONDS = 1f

    private const val READY_TOLERANCE_SECONDS = 0.001f
  }
}
