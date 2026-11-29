package net.bestia.zone.worldevent.rift

/** A Temper held a rift still for another real hour. Published on the tick thread. */
data class RiftTemperHeldEvent(
  val riftId: Long,
  val provinceIndex: Int,
)
