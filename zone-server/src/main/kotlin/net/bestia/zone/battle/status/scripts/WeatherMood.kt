package net.bestia.zone.battle.status.scripts

import net.bestia.zone.battle.ecs.effects.ActiveStatusEffect
import net.bestia.zone.battle.status.StatusEffectScript
import net.bestia.zone.battle.status.StatusValueRecalcContext
import net.bestia.zone.ecs.core.World
import net.bestia.zone.util.EntityId

/**
 * An owned bestia in weather its species likes or dislikes. It only changes stamina recovery, which happens at rest.
 * `EnvironmentalExposureSystem` renews it on every weighing, like [WeatherDiscomfort].
 */
abstract class WeatherMood(private val staminaRegenPercent: Int) : StatusEffectScript {

  override val isPersisted: Boolean = false
  override val showsCountdown: Boolean = false
  override val isCancellable: Boolean = false

  override fun durationSeconds(level: Int): Double {
    return WeatherDiscomfort.LINGER_SECONDS
  }

  override fun apply(world: World, entityId: EntityId, context: StatusValueRecalcContext, effect: ActiveStatusEffect) {
    context.addStaminaRegen(percent = staminaRegenPercent)
  }
}
