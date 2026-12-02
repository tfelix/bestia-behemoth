package net.bestia.zone.battle.status.scripts

import net.bestia.zone.battle.status.StatusEffectScript

/**
 * An icon for a body outside its comfort window. It changes no value: `EnvironmentalExposureSystem` drains the stamina
 * and renews this on every weighing, so it fades soon after the body is comfortable again.
 */
abstract class WeatherDiscomfort : StatusEffectScript {

  override val isPersisted: Boolean = false
  override val showsCountdown: Boolean = false

  override fun durationSeconds(level: Int): Double {
    return LINGER_SECONDS
  }

  private companion object {
    /** More than two of exposure's five-second weighings, so the icon never blinks out between them. */
    const val LINGER_SECONDS = 12.0
  }
}
