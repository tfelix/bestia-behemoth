package net.bestia.zone.casting

import net.bestia.zone.ecs.core.World
import net.bestia.zone.geometry.Vec3L
import net.bestia.zone.util.EntityId

/** Breaks a seal stone, for Unbind. A port: seal stones sit above the casting slice. */
fun interface SealUnbinding {

  /** False when no seal stone stands at [at]. */
  fun unbind(world: World, caster: EntityId, at: Vec3L): Boolean
}
