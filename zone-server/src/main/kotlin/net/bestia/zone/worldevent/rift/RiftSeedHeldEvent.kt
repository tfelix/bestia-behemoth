package net.bestia.zone.worldevent.rift

import net.bestia.zone.geometry.Vec3L
import net.bestia.zone.util.EntityId

/** [casterEntityId] stopped the clock of knot [riftId] with Hold the Seed, standing at [at]. Tick thread. */
data class RiftSeedHeldEvent(
  val riftId: Long,
  val provinceIndex: Int,
  val casterEntityId: EntityId,
  val at: Vec3L?,
)
