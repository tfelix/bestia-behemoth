package net.bestia.zone.casting

import net.bestia.zone.ecs.core.World
import net.bestia.zone.util.EntityId

/** What the Orders' reading rank skills show their caster. A port: the Orders sit above the casting slice. */
interface OrderSenses {

  /** Measure: the exact mana where [caster] stands. */
  fun measure(world: World, caster: EntityId)

  /** Scent the Wound: the seal stones and rift knots in [caster]'s province. */
  fun scentWounds(world: World, caster: EntityId)

  /** Rally: [caster]'s spot, on the map of every member of its Order. */
  fun rally(world: World, caster: EntityId)
}
