package net.bestia.worldgen.atonement

/** Station channels on a `FeatureKind.ATONEMENT_SHRINE` marker. */
object AtonementShrineChannels {

  /** Place in the order the stage chose the shrines, 0 first. Unique and stable within one world. */
  const val INDEX = "index"

  /** Metres to the nearest settlement, standing or ruined. The stage picks the largest first. */
  const val REMOTENESS = "remoteness"

  /** Metres from the marker to the edge of the platform the chunk tier builds. */
  const val RADIUS = "radius"
}
