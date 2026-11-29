package net.bestia.zone.worldevent.rift

import net.bestia.zone.geometry.Vec3L
import net.bestia.zone.util.EntityId

/** A rift was sealed at its gate [at], by [sealerEntityId] if a Dispel did it. Published on the tick thread. */
data class RiftSealedEvent(
  val riftId: Long,
  val provinceIndex: Int,
  val sealerEntityId: EntityId?,
  val at: Vec3L?,
)
