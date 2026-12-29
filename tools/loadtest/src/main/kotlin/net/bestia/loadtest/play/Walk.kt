package net.bestia.loadtest.play

import net.bestia.protocol.PathComponentSMSGProto.PathComponentSMSG
import net.bestia.protocol.Vec3OuterClass.Vec3

/**
 * A walk the zone announced. The zone sends its tiles once and then nothing until it ends, so where the walker
 * is in between has to be worked out from its speed, as the real client does.
 */
class Walk(
  private val start: Vec3,
  private val tiles: List<Vec3>,
  private val metresPerSecond: Float,
  private val beganAtNanos: Long = System.nanoTime()
) {

  val end: Vec3
    get() = tiles.last()

  /** The last tile reached. */
  fun tileNow(): Vec3 {
    val reached = tilesReached()
    return if (reached == 0) start else tiles[reached - 1]
  }

  /** The tile being stepped onto. The zone joins a new walk onto the running one there. */
  fun nextTile(): Vec3 {
    return tiles[tilesReached().coerceAtMost(tiles.size - 1)]
  }

  private fun tilesReached(): Int {
    var covered = (System.nanoTime() - beganAtNanos) / NANOS_PER_SECOND * metresPerSecond
    var from = start
    for ((index, tile) in tiles.withIndex()) {
      covered -= Tiles.metresBetween(from, tile)
      if (covered < 0) {
        return index
      }
      from = tile
    }
    return tiles.size
  }

  companion object {
    private const val NANOS_PER_SECOND = 1e9

    /** Null for a stop, which the zone sends as an empty path. */
    fun of(path: PathComponentSMSG, start: Vec3?, metresPerSecond: Float): Walk? {
      if (!path.hasPath() || !path.path.hasFirst()) {
        return null
      }
      val tiles = tilesOf(path)
      return Walk(start ?: tiles.first(), tiles, metresPerSecond)
    }

    private fun tilesOf(path: PathComponentSMSG): List<Vec3> {
      var tile = path.path.first
      val tiles = arrayListOf(tile)
      for ((dx, dy, dz) in path.path.deltasList.chunked(3)) {
        tile = Tiles.at(tile.x + dx, tile.y + dy, tile.z + dz)
        tiles.add(tile)
      }
      return tiles
    }
  }
}
