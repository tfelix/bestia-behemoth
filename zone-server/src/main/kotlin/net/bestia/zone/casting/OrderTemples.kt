package net.bestia.zone.casting

import net.bestia.zone.ecs.core.World
import net.bestia.zone.util.EntityId

/** What the Orders' temple skills do. A port: the Orders sit above the casting slice. */
interface OrderTemples {

  /** Temple Road: the caster walks to its Order's nearest temple. False when its Order has none. */
  fun walkTempleRoad(world: World, caster: EntityId): Boolean

  /** A rite at the caster's own temple moves the province's mana. False when no temple of its Order is near. */
  fun holdRite(world: World, caster: EntityId, rite: TempleRite): Boolean

  /** Read the Flux: the exact mana at the caster's own temple. */
  fun readTheFlux(world: World, caster: EntityId)

  /** Vigil: the open rifts of the province of the caster's own temple, and how often each was kindled. */
  fun keepVigil(world: World, caster: EntityId)

  /** World Gauge and True Hour: where the world stands against its life span, and the three Covenant bars. */
  fun readWorldGauge(world: World, caster: EntityId)
}

/** Which way a temple rite moves the mana: Chaos raises it, Eternity lowers it, the Circle evens it. */
enum class TempleRite {
  FLUX,
  QUIET,
  COUNTERWEIGHT,
}
