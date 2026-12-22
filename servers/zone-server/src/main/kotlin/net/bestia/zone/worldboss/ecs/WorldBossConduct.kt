package net.bestia.zone.worldboss.ecs

import net.bestia.zone.ai.core.state.Blackboard
import net.bestia.zone.ai.domain.bestia.BestiaDomain
import net.bestia.zone.geometry.Vec3L
import net.bestia.zone.worldboss.WorldBossState
import net.bestia.zone.worldboss.agenda.BossActivity
import net.bestia.zone.worldboss.agenda.BossTerritory
import org.springframework.stereotype.Component

/**
 * Has the AI of a world boss's body do what its agenda says. It walks home whenever home moves on along the way, and
 * its drives are held, so it lies down when the agenda rests and never because it is tired.
 */
@Component
class WorldBossConduct(private val territory: BossTerritory) {

  /** On the tick. [at] is where the body stands. */
  fun steer(state: WorldBossState, memory: Blackboard, at: Vec3L, now: Long) {
    territory.standingAt(state.positionAt(now))?.let { memory.set(BestiaDomain.HOME_POSITION, it, Blackboard.PERMANENT) }
    val roams = roamingRadiusOf(state, now)
    memory.set(BestiaDomain.WANDER_RADIUS, roams, Blackboard.PERMANENT)

    memory.set(BestiaDomain.HUNGER, 0)
    val home = memory.get(BestiaDomain.HOME_POSITION)
    if (state.isRestingAt(now) && home != null && at.distance(home) <= roams) {
      memory.set(BestiaDomain.TIREDNESS, WORN_OUT)
      memory.remove(BestiaDomain.RESTED)
    } else {
      memory.set(BestiaDomain.TIREDNESS, 0)
    }

    if (state.activity == BossActivity.HUNT && state.hasArrived(now)) {
      memory.set(BestiaDomain.HUNTS_PREY, true)
    } else {
      memory.remove(BestiaDomain.HUNTS_PREY)
    }
  }

  /** How far it strays from where the agenda has it, in tiles. */
  private fun roamingRadiusOf(state: WorldBossState, now: Long): Long {
    if (!state.hasArrived(now)) return ON_THE_WAY

    return when (state.activity) {
      BossActivity.PATROL -> 24
      BossActivity.HUNT -> 40
      else -> 4
    }
  }

  private companion object {
    const val ON_THE_WAY = 4L
    const val WORN_OUT = 100
  }
}
