package net.bestia.zone.battle.status.scripts

import net.bestia.zone.battle.Element
import net.bestia.zone.battle.ecs.status.CombatStats
import net.bestia.zone.battle.ecs.status.Nature
import net.bestia.zone.battle.status.StatusEffectHookContext
import net.bestia.zone.battle.status.StatusEffectId
import net.bestia.zone.battle.status.StatusEffectScript
import org.springframework.stereotype.Component

/**
 * Soaked by rain or deep water. Fire and earth hurt the bearer less, water and wind more, and it cannot burn.
 * `EnvironmentalExposureSystem` renews it while the bearer stays in the wet. A water body never gets wet.
 */
@Component
class Wet : StatusEffectScript {

  override val isPersisted: Boolean = false
  override val showsCountdown: Boolean = false

  override fun durationSeconds(level: Int): Double {
    return LINGER_SECONDS
  }

  override fun onApply(context: StatusEffectHookContext) {
    val world = context.world
    val element = world.get(context.hostId, CombatStats::class)?.values?.elementOverride
      ?: world.get(context.hostId, Nature::class)?.element
    if (element?.base == Element.WATER) {
      context.removeSelf()
      return
    }

    context.removeEffect(StatusEffectId.BURNING)
  }

  companion object {
    /** A body stays wet this long after it left the rain or the water. */
    const val LINGER_SECONDS = 30.0

    /** The factor on a hit of [attackElement] against a wet body, beside the element table. */
    fun elementWeightOf(attackElement: Element): Float {
      return when (attackElement.base) {
        Element.FIRE, Element.EARTH -> WEAKENED
        Element.WATER, Element.WIND -> STRENGTHENED
        else -> 1f
      }
    }

    private const val WEAKENED = 0.75f
    private const val STRENGTHENED = 1.25f
  }
}
