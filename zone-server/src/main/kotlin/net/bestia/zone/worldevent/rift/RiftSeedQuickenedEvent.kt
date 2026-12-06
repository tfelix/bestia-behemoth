package net.bestia.zone.worldevent.rift

import net.bestia.zone.geometry.Vec3L
import net.bestia.zone.util.EntityId

/** [casterEntityId] tore the rift of knot [riftId] open with Quicken the Seed, standing at [at]. Tick thread. */
data class RiftSeedQuickenedEvent(
  val riftId: Long,
  val provinceIndex: Int,
  val casterEntityId: EntityId,
  val at: Vec3L?,
)
