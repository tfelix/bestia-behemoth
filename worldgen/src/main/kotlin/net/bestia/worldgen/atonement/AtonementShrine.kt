package net.bestia.worldgen.atonement

/** One Shrine of Atonement [AtonementShrineStage] placed, in map metres. */
data class AtonementShrine(
  /** Unique and stable within one world. */
  val index: Int,
  val x: Double,
  val y: Double
)
