package net.bestia.zone.casting

import net.bestia.zone.ecs.core.World
import net.bestia.zone.util.EntityId

/** Keeps a rift's seal window open longer, for Bulwark. A port: rifts sit above the casting slice. */
fun interface RiftBulwarking {

  /** False when [gate] has no open seal window, or one already made longer. */
  fun bulwark(world: World, gate: EntityId, caster: EntityId): Boolean
}
