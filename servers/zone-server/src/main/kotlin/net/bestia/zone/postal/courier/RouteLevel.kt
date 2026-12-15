package net.bestia.zone.postal.courier

/** Whether a carrier may take a road: its danger must not be far above the carrier's own level. */
object RouteLevel {

  /** How many levels above the carrier a road's danger may be. */
  const val MARGIN = 10

  fun mayCarry(carrierLevel: Int, dangerLevel: Int): Boolean = dangerLevel <= carrierLevel + MARGIN
}
