package net.bestia.zone.cluster.ghost

import net.bestia.zone.ecs.core.World
import net.bestia.zone.util.EntityId

/**
 * One small change that this node made to the copy of an entity, for the node that simulates it to make too:
 * a recipe learned, points gained. Small, so that two nodes that change the same component both count.
 * It travels between nodes, so it holds values only.
 */
interface ChangeForOwner {

  /** On the tick of the node that simulates [entityId]. */
  fun applyTo(world: World, entityId: EntityId)

  companion object {

    /** Call it after the same change to the copy. Does nothing for an entity this node simulates. */
    fun owe(world: World, entityId: EntityId, change: ChangeForOwner) {
      if (world.isGhost(entityId)) world.oweToOwner(entityId, change)
    }
  }
}
