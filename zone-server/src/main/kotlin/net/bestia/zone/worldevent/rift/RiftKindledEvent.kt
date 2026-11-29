package net.bestia.zone.worldevent.rift

import net.bestia.zone.geometry.Vec3L
import net.bestia.zone.util.EntityId

/** [kindlerEntityId] kindled a rift at its gate [at]. Published on the tick thread. */
data class RiftKindledEvent(
  val riftId: Long,
  val provinceIndex: Int,
  val kindlerEntityId: EntityId,
  val at: Vec3L?,
)
