package net.bestia.zone.battle.ecs.effects

import net.bestia.zone.ecs.core.ComponentClassSet
import net.bestia.zone.ecs.core.World
import net.bestia.zone.geometry.Vec3L

/** Building pieces an area strikes. They are not entities, so the interest index cannot find them. */
interface AreaPieceStrikes {

  val reads: ComponentClassSet

  fun strike(world: World, effect: AreaEffect, origin: Vec3L, radius: Long)
}
