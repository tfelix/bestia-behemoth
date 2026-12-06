package net.bestia.zone.casting

import net.bestia.zone.ecs.core.World
import net.bestia.zone.util.EntityId

/**
 * The Orders' rank-5 rites at a rift seed, the knot a rift gathers in before it opens. A port: rifts sit above the
 * casting slice. Each acts on the nearest knot within reach of [caster] and tells the caster why it failed.
 */
interface RiftSeedRites {

  /** Whether a knot lies within reach of [caster]; asked before the cast bar. */
  fun seedNear(world: World, caster: EntityId): Boolean

  /** Quicken the Seed: the knot opens at once. False when none is near, or a hold beats [potency]. */
  fun quicken(world: World, caster: EntityId, potency: Int): Boolean

  /** Seal the Seed: the knot ends in a seal stone. False when none is near, or a hold beats [potency]. */
  fun seal(world: World, caster: EntityId, potency: Int): Boolean

  /** Hold the Seed: the knot's clock stops at [potency]. False when none is near. */
  fun hold(world: World, caster: EntityId, potency: Int): Boolean
}
