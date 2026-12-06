package net.bestia.zone.casting

import net.bestia.bnet.proto.OperationErrorProto.OpError
import net.bestia.zone.ecs.core.World
import net.bestia.zone.util.EntityId

/** Raise a Ward: a ward pillar where the caster stands, or emptying a full one beside it. A port, like [RiftKindling]. */
interface WardRites {

  /** Why Raise a Ward cannot go ahead where [caster] stands, or null. Only reads: asked before the cast bar. */
  fun refusal(world: World, caster: EntityId): OpError?

  /** Empties the full ward pillar beside [caster], or else raises one there. False, and the caster told why, if neither. */
  fun raise(world: World, caster: EntityId): Boolean
}
