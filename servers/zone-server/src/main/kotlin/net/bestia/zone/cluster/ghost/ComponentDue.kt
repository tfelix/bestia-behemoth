package net.bestia.zone.cluster.ghost

import net.bestia.zone.ecs.core.Component
import net.bestia.zone.ecs.core.World
import net.bestia.zone.util.EntityId

/**
 * A component as this node set it on the copy of an entity. The node that simulates the entity takes it over
 * as it is, so the last one written wins: only for what a player decides itself, like an oath. Anything that
 * adds up is a [ChangeForOwner].
 */
class ComponentDue(val component: Component) {

  companion object {

    /** Call it after a change to [component] of [entityId]. Does nothing for an entity this node simulates. */
    fun owe(world: World, entityId: EntityId, component: Component) {
      if (world.isGhost(entityId)) world.oweToOwner(entityId, ComponentDue(component))
    }
  }
}
