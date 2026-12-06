package net.bestia.zone.worldevent.rift

import net.bestia.zone.geometry.Vec3L
import net.bestia.zone.util.EntityId

/** [casterEntityId] ended knot [riftId] with Seal the Seed; its seal stone stands at [stoneAt]. Tick thread. */
data class RiftSeedSealedEvent(
  val riftId: Long,
  val provinceIndex: Int,
  val casterEntityId: EntityId,
  val stoneAt: Vec3L,
)
