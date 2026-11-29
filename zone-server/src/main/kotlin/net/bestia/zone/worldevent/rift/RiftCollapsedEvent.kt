package net.bestia.zone.worldevent.rift

/** A rift collapsed after Chaos kindled it [kindles] times. Published on the tick thread. */
data class RiftCollapsedEvent(
  val riftId: Long,
  val provinceIndex: Int,
  val kindles: Int,
)
