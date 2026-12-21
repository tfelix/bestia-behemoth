package net.bestia.zone.battle.ecs.attack

import net.bestia.zone.ecs.core.Component

/**
 * How long until this entity may swing again. Armed by `AttackExecutionService` on a swing that resolved and
 * counted down by [AttackSystem]; zero means ready, and so does having no component at all.
 *
 * Server-side bookkeeping only - deliberately not [net.bestia.zone.sync.Dirtyable]. Never removed once
 * created, because a removal defers to the end of the tick and would leave the entity looking on-cooldown for
 * a tick longer than it is.
 */
class AttackDelay(
  var remainingSeconds: Float = 0f
) : Component {

  /** A sliver left over by rounding counts as ready, or the swing would wait a whole tick for it. */
  fun countDown(seconds: Float) {
    val left = remainingSeconds - seconds
    remainingSeconds = if (left < READY_TOLERANCE_SECONDS) 0f else left
  }

  private companion object {
    const val READY_TOLERANCE_SECONDS = 0.001f
  }
}
