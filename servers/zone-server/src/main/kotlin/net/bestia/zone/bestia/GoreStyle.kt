package net.bestia.zone.bestia

/**
 * How a species' body comes apart when a violent blow kills it, see [net.bestia.zone.entity.ecs.Dead.violent]. The
 * client draws it, from the style of the same name in its `Game/Entity/Gore/DB`.
 */
enum class GoreStyle {
  /** Torn into pieces, with blood. */
  FLESH,

  /** Bursts into lumps of its own jelly. */
  SLIME,

  /** Broken into parts, over a puddle of oil. */
  MACHINE,

  /** Shattered into dry shards and dust: stone, ice, bone and wood. */
  BRITTLE,

  /** Never comes apart, such as a ghost or a townsperson. */
  NONE,
}
