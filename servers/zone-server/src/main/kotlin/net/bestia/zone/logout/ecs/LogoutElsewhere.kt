package net.bestia.zone.logout.ecs

import net.bestia.zone.ecs.core.World
import net.bestia.zone.util.EntityId

/**
 * The logout of a player whose master another node simulates, while the player drives a bestia on this one.
 * The master is what logs out, so the countdown runs where it lives.
 */
interface LogoutElsewhere {

  /** On the tick. @return false when the master lives in this world: the caller starts the countdown here */
  fun request(world: World, masterEntityId: EntityId, accountId: Long): Boolean

  /** On the tick. Stops the countdown of a master that another node simulates. */
  fun cancel(world: World, masterEntityId: EntityId, accountId: Long)

  /** The master of [accountId] logged out here. The node the account plays on, if it is another, ends the session. */
  fun ended(accountId: Long)
}
