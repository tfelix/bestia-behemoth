package net.bestia.zone.ai.perception

import net.bestia.worldgen.core.Faction
import net.bestia.zone.ecs.core.ComponentClassSet
import net.bestia.zone.ecs.core.World
import net.bestia.zone.util.EntityId

/** Whom an Order's guard drives off besides the wild that hunts on sight. The faction slice answers it, from above. */
interface OrderGuarding {

  val reads: ComponentClassSet

  fun isOrderFoe(world: World, guard: EntityId, order: Faction, candidate: EntityId): Boolean
}
