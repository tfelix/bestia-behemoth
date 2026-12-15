package net.bestia.bus.contract

/** A box on the map in metres, west to east and south to north. */
data class MapBounds(val west: Double, val south: Double, val east: Double, val north: Double) {

  fun meets(other: MapBounds): Boolean {
    return west <= other.east && other.west <= east && south <= other.north && other.south <= north
  }
}
