package net.bestia.zone.worldevent.rift

import net.bestia.zone.geometry.Vec3L
import net.bestia.zone.util.EntityId

/** [tempererEntityId] tempered a rift at its gate [at]. Published on the tick thread. */
data class RiftTemperedEvent(
  val riftId: Long,
  val provinceIndex: Int,
  val tempererEntityId: EntityId,
  val at: Vec3L?,
)
