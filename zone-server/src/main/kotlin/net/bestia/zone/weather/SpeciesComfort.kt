package net.bestia.zone.weather

/** A species' own comfort window. A port, because the species catalogue sits above the weather. */
fun interface SpeciesComfort {

  /** Null for a species without one, which bears what a master bears. */
  fun comfortWindowOf(speciesId: Long): ComfortWindow?
}
