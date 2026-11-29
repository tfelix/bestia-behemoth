package net.bestia.zone.casting

import net.bestia.zone.ecs.core.World
import net.bestia.zone.util.EntityId

/** Feeds the rift behind a gate, for Kindle. A port: rifts sit above the casting slice. */
fun interface RiftKindling {

  /** False when [gate] is no gate of an open rift, or a Temper holds that rift still. */
  fun kindle(world: World, gate: EntityId, caster: EntityId): Boolean
}
