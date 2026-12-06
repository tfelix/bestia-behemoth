package net.bestia.zone.worldevent.ward

import net.bestia.zone.geometry.Vec3L
import net.bestia.zone.util.EntityId

/** [emptierEntityId] emptied the full ward pillar at [at]. Published on the tick thread. */
data class WardEmptiedEvent(
  val provinceIndex: Int,
  val emptierEntityId: EntityId,
  val at: Vec3L,
)
