package net.bestia.zone.cluster

import net.bestia.zone.ecs.core.World
import net.bestia.zone.geometry.Vec3L
import net.bestia.zone.util.EntityId

/** Entities that belong to a place but carry no `Position`, so a look at positions does not find them. A den is one. */
interface CellResidents {

  /**
   * Names the residents at the places [isLeaving] matches and drops them from whatever index finds them by
   * place. The caller takes them out of the world. On the tick.
   */
  fun takeOut(world: World, isLeaving: (Vec3L) -> Boolean): List<EntityId>
}
