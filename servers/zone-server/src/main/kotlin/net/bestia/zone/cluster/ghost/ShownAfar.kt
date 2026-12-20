package net.bestia.zone.cluster.ghost

import net.bestia.zone.ecs.core.World
import net.bestia.zone.util.EntityId

/** Names entities of this node that another node needs a copy of, wherever they stand. */
fun interface ShownAfar {

  /** Calls [found] for each such entity and the node that needs it. On the tick. */
  fun each(world: World, found: (id: EntityId, nodeId: Int) -> Unit)
}
