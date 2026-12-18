package net.bestia.zone.cartography.tile

/**
 * The zoom levels the map serves, finest first.
 *
 * A configured list such as 0, 3, 6 rather than every level the world has: each level is a full set of tiles to
 * render, keep and send, and a map reads well on a few of them. A client zooms between these and nothing else.
 */
class MapLevels private constructor(val served: List<Int>) {

  val finest: Int get() = served.first()

  val coarsest: Int get() = served.last()

  fun serves(level: Int): Boolean {
    return level in served
  }

  companion object {

    /**
     * @param configured the levels asked for. Empty for every level up to [topLevel].
     * @param topLevel the coarsest level a world of this size has, see [TileId.topLevel].
     * @throws IllegalArgumentException when none of [configured] exists in this world: a map with no level
     *   answers every request with nothing, and that should stop the boot and not surprise a player.
     */
    fun of(configured: List<Int>, topLevel: Int): MapLevels {
      if (configured.isEmpty()) return MapLevels((0..topLevel).toList())

      val served = configured.filter { it in 0..topLevel }.distinct().sorted()
      require(served.isNotEmpty()) { "cartography.levels $configured has no level in 0..$topLevel" }

      return MapLevels(served)
    }
  }
}
