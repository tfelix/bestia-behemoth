package net.bestia.zone.entity.observe

import net.bestia.zone.ecs.core.ComponentClassSet
import net.bestia.zone.ecs.core.World

/**
 * Hears every wild bestia caught in a trap, told as the [KillFact] a kill of it would be. Kept apart from
 * [KillObserver], so only who asks for it - such as bounties, where a catch ends a target like a kill - counts a
 * catch as a kill. On the tick, before the creature leaves the world.
 */
interface CatchObserver {

  val reads: ComponentClassSet

  fun onCaught(world: World, catch: KillFact)
}
