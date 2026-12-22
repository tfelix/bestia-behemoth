package net.bestia.zone.battle.ecs.level

import net.bestia.zone.ecs.core.ComponentClassSet
import net.bestia.zone.ecs.core.World
import net.bestia.zone.util.EntityId

/** Hears of every single level a master reaches, also of several in one tick. On the tick. */
interface MasterLevelObserver {
  val reads: ComponentClassSet

  fun onLevelReached(world: World, masterEntityId: EntityId, level: Int)
}
