package net.bestia.zone.worldevent.rift

/** Hold the Seed held knot [riftId] still for another real hour. Tick thread. */
data class RiftSeedHoldHeldEvent(
  val riftId: Long,
  val provinceIndex: Int,
)
