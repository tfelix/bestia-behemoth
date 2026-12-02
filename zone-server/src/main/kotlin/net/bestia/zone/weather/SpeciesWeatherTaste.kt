package net.bestia.zone.weather

/** A species' liked and disliked weather. A port, because the species catalogue sits above the weather. */
fun interface SpeciesWeatherTaste {

  /** Null for a species that does not care about the weather. */
  fun weatherTasteOf(speciesId: Long): WeatherTaste?
}
