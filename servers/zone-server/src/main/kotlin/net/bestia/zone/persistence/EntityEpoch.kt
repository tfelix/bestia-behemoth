package net.bestia.zone.persistence

import net.bestia.zone.ecs.core.Component
import net.bestia.zone.ecs.core.World
import net.bestia.zone.util.EntityId

/**
 * How often the entity has changed nodes. Every save carries it, and a row refuses a save with a lower one:
 * a node that gave the entity away, or lost it without knowing, cannot overwrite what the new owner saved.
 */
data class EntityEpoch(val value: Long) : Component {

  companion object {
    /** For the node that takes the entity over, before its first save there. */
    fun raise(world: World, id: EntityId): EntityEpoch {
      val raised = EntityEpoch(of(world, id) + 1)
      world.add(id, raised)

      return raised
    }

    /** For an entity that comes back from its row, whose [stored] epoch refuses every save below it. */
    fun resume(world: World, id: EntityId, stored: Long) {
      if (stored > 0L) world.add(id, EntityEpoch(stored))
    }

    /** Zero for an entity that never changed nodes. */
    fun of(world: World, id: EntityId): Long {
      return world.get(id, EntityEpoch::class)?.value ?: 0L
    }
  }
}
