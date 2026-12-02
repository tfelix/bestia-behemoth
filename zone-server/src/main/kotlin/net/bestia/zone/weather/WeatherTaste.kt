package net.bestia.zone.weather

import net.bestia.worldgen.climate.WeatherKind

/** The weather a species likes and dislikes. It only changes how fast the species recovers stamina at rest. */
data class WeatherTaste(
  val likes: Set<WeatherKind> = emptySet(),
  val dislikes: Set<WeatherKind> = emptySet(),
) {

  init {
    require(likes.none { it in dislikes }) { "a weather is liked and disliked at once: ${likes.intersect(dislikes)}" }
  }
}
