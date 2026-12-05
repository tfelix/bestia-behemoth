package net.bestia.zone.item.mining.deposit

import net.bestia.worldgen.core.ChunkColumnSource
import net.bestia.worldgen.core.ChunkPos
import net.bestia.worldgen.core.WorldConfig
import net.bestia.worldgen.voxel.OreBlocks
import net.bestia.worldgen.voxel.VoxelChunk
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min

/**
 * How many ore blocks a body was generated with, read off the generated chunks rather than its tonnage: caves,
 * cellars and buildings took their share out of the rock, and only the chunks know how much.
 *
 * Pure and thread-safe, as the column source and the materializer are. A large body is a few hundred chunks.
 */
class OreDepositCount(
  private val config: WorldConfig,
  private val columns: ChunkColumnSource,
  private val materialize: (ChunkPos) -> VoxelChunk,
) {

  fun of(deposit: OreDeposit): Long {
    val extent = config.chunkExtent
    var count = 0L

    for (cx in floor((deposit.x - deposit.radius) / extent).toInt()..floor((deposit.x + deposit.radius) / extent).toInt()) {
      for (cy in floor((deposit.y - deposit.radius) / extent).toInt()..floor((deposit.y + deposit.radius) / extent).toInt()) {
        count += countColumn(deposit, cx, cy)
      }
    }

    return count
  }

  private fun countColumn(deposit: OreDeposit, cx: Int, cy: Int): Long {
    val heights = columns.heights(ChunkPos(cx, cy, 0), 0)
    val covered = ArrayList<Int>()
    var lowest = Double.MAX_VALUE
    var highest = -Double.MAX_VALUE

    for (localY in 0 until config.chunkSize) {
      for (localX in 0 until config.chunkSize) {
        val (east, north) = config.columnCenter(ChunkPos(cx, cy, 0), localX, localY)
        if (!deposit.covers(east, north)) continue

        covered += localY * config.chunkSize + localX
        lowest = min(lowest, heights[localX, localY])
        highest = max(highest, heights[localX, localY])
      }
    }
    if (covered.isEmpty()) return 0

    // The body's middle follows the ground above it, so its vertical span is the ground's span shifted down.
    val bottom = floor((lowest - deposit.depth - deposit.halfHeight) / config.voxelSize).toInt() - 1
    val top = ceil((highest - deposit.depth + deposit.halfHeight) / config.voxelSize).toInt() + 1
    var count = 0L

    for (cz in Math.floorDiv(bottom, config.chunkHeight)..Math.floorDiv(top, config.chunkHeight)) {
      val chunk = materialize(ChunkPos(cx, cy, cz))
      for (column in covered) {
        val localX = column % config.chunkSize
        val localY = column / config.chunkSize
        for (localZ in 0 until config.chunkHeight) {
          if (OreBlocks.isOre(chunk[localX, localY, localZ])) count++
        }
      }
    }

    return count
  }
}
