package net.bestia.zone.cluster.ghost

import net.bestia.zone.ecs.core.World
import net.bestia.zone.geometry.Vec3L
import net.bestia.zone.util.EntityId

/**
 * Names the entities that a neighbour node needs a copy of while they stand at its border. Implemented by the
 * slice that knows what another node's entities can do to them.
 */
fun interface BorderResidents {

  /** Calls [found] for each such entity of this node, wherever it stands. On the tick. */
  fun each(world: World, found: (id: EntityId, at: Vec3L) -> Unit)
}
