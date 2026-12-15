package net.bestia.zone.worldevent.rift

import net.bestia.zone.geometry.Vec3L
import net.bestia.zone.util.EntityId

/** [breakerEntityId] broke the seal stone at [at]. Published on the tick thread. */
data class SealStoneBrokenEvent(
  val provinceIndex: Int,
  val breakerEntityId: EntityId,
  val at: Vec3L,
)
