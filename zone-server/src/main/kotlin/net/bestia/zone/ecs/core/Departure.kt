package net.bestia.zone.ecs.core

/** Why an entity left a world. */
enum class Departure {
  /** The entity is no more. Whoever saw it is told. */
  DESTROYED,

  /** The entity lives on in another world: nobody is told and nothing saved about it is deleted. */
  EVICTED,
}
