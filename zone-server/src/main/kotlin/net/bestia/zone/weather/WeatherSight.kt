package net.bestia.zone.weather

import net.bestia.zone.geometry.Vec3L

/** How much of its sight a creature keeps at a spot in the weather there. See [WorldWeatherSight]. */
fun interface WeatherSight {

  /** `1` for full sight. [speciesId] is null for anything that is not a bestia. */
  fun sightShareAt(at: Vec3L, speciesId: Long?): Double
}
