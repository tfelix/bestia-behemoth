package net.bestia.zone.cluster.handoff

import net.bestia.zone.ecs.core.World
import net.bestia.zone.util.EntityId

/** Does on this node what a player asked for on another one. Implemented by the slice that owns logout and leaving. */
interface MasterOrderTaker {

  /** On the tick. [masterEntityId] lives in this world, and its player drives a bestia on another node. */
  fun take(world: World, masterEntityId: EntityId, order: MasterOrders.Kind)

  /** Off the tick. The master of [accountId] left the world, here or on another node: nothing is played here any more. */
  fun playIsOver(accountId: Long)
}
