package net.bestia.zone.cluster

/** When in a cell load something comes in. The boot runners keep the same order by their `@Order`. */
enum class CellLoadStage {
  /** The ground itself. Water, structures and entities stand on it. */
  TERRAIN,

  /** What stands at a place and is no saved entity: dens, structures, held water, scars. */
  PLACES,

  /** What is put onto entities once they are there, such as their saved status effects. */
  AFTER_ENTITIES,
}
