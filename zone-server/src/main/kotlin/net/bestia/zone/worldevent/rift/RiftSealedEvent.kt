package net.bestia.zone.worldevent.rift

import net.bestia.zone.util.EntityId

/** A rift was sealed, by [sealerEntityId] if a Dispel did it. Published on the tick thread. */
data class RiftSealedEvent(
  val riftId: Long,
  val provinceIndex: Int,
  val sealerEntityId: EntityId?,
)
