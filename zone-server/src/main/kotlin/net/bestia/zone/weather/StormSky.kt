package net.bestia.zone.weather

import net.bestia.worldgen.climate.WeatherKind
import net.bestia.zone.geometry.Vec3L

/** Whether a storm rages at a spot: the weather an owned bestia hides from. See [WeatherStormSky]. */
fun interface StormSky {

  fun isStormAt(at: Vec3L): Boolean

  companion object {
    /** No mana storm: no roof keeps one off, so hiding from it would only stop the work. */
    val STORMS = setOf(
      WeatherKind.THUNDERSTORM, WeatherKind.HEAVY_RAIN, WeatherKind.BLIZZARD, WeatherKind.SANDSTORM, WeatherKind.TORNADO,
    )
  }
}
