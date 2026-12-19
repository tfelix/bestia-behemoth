package net.bestia.zone.cluster.handoff

import net.bestia.zone.ecs.core.World
import net.bestia.zone.util.EntityId

/** Hears of entities that are about to leave this world for another node, while their components can still be read. */
fun interface HandoffWatcher {

  fun leaving(world: World, ids: List<EntityId>, toNodeId: Int)
}
