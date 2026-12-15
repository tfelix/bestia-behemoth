package net.bestia.zone.geometry

/**
 * Names ground that one node has to simulate whole, such as a town or a lair. The cells it touches change
 * their owner only together.
 */
fun interface UndividedGround {

  /** At boot, once the source has loaded what it knows. */
  fun grounds(): List<Ground>

  /** A circle on the map, in metres. */
  data class Ground(val x: Double, val y: Double, val radius: Double)
}
