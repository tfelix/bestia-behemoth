package net.bestia.zone.cluster.handoff

import net.bestia.zone.ecs.core.World
import net.bestia.zone.util.EntityId

/**
 * What a change of the driven entity means for the game, when the session changes its node with it. Each runs
 * on the tick of the node it speaks of.
 */
interface DrivenEntityHooks {

  /** The session left this node: the player does not drive [entityId] any more. */
  fun released(world: World, accountId: Long, entityId: EntityId)

  /** The session came to this node: the player drives [entityId] from now on. */
  /** On the tick. A session is about to arrive for [entityId]: it must not leave the world meanwhile. */
  fun claimed(world: World, entityId: EntityId)

  fun taken(world: World, accountId: Long, entityId: EntityId)

  /** No node holds the entity the player asked for. The session is back on this node as it was. */
  fun notFound(accountId: Long)
}
