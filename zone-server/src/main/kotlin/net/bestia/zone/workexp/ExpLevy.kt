package net.bestia.zone.workexp

import net.bestia.zone.ecs.core.ComponentClassSet
import net.bestia.zone.ecs.core.World
import net.bestia.zone.util.EntityId

/**
 * Takes a cut of EXP before the player gets it, such as a guild's tax: of a kill's share and of everything [ExpPayout]
 * pays alike. A port: the slices that levy sit above this one.
 *
 * Called on the tick, from the death system's deferred EXP block or a payout. It must only read the world and hand work
 * off: no database, no blocking.
 */
interface ExpLevy {
  /** What [levy] reads, so the death system can declare it. */
  val reads: ComponentClassSet

  /** @return how much of [amount] the player behind [masterEntityId] keeps */
  fun levy(world: World, masterEntityId: EntityId, amount: Int): Int
}
