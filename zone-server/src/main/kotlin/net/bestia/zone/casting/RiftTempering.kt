package net.bestia.zone.casting

import net.bestia.zone.ecs.core.World
import net.bestia.zone.util.EntityId

/** Holds the rift behind a gate still, for Temper. A port: rifts sit above the casting slice. */
fun interface RiftTempering {

  /** False when [gate] is no gate of an open rift. [potency] is what a Dispel has to beat. */
  fun temper(world: World, gate: EntityId, caster: EntityId, potency: Int): Boolean
}
