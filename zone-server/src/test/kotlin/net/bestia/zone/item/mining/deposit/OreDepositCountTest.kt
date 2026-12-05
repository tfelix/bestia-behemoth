package net.bestia.zone.item.mining.deposit

import net.bestia.worldgen.core.ChunkColumnSource
import net.bestia.worldgen.core.ChunkPos
import net.bestia.worldgen.core.ColumnHeights
import net.bestia.worldgen.core.WorldConfig
import net.bestia.worldgen.resource.ResourceType
import net.bestia.worldgen.voxel.BlockType
import net.bestia.worldgen.voxel.VoxelChunk
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class OreDepositCountTest {

  private val config = WorldConfig(seed = 1L, chunkSize = 32, chunkHeight = 32, voxelSize = 1.0)
  private val flat = ChunkColumnSource { chunk, halo -> ColumnHeights.build(chunk, config.chunkSize, halo) { _, _ -> 50.0 } }
  private val read = ArrayList<ChunkPos>()

  @Test
  fun `counts the ore blocks over the body and nothing beside it`() {
    val chunks = mapOf(
      ChunkPos(0, 0, 1) to VoxelChunk(ChunkPos(0, 0, 1), 32, 32).apply {
        this[16, 16, 13] = BlockType.ORE_IRON_SMALL
        this[17, 16, 13] = BlockType.ORE_IRON_RICH
        // Rock over the body, and ore well beside it.
        this[16, 17, 13] = BlockType.STONE
        this[2, 2, 13] = BlockType.ORE_IRON_SMALL
      }
    )
    val count = OreDepositCount(config, flat) { chunk ->
      read += chunk
      chunks[chunk] ?: VoxelChunk(chunk, 32, 32)
    }

    assertEquals(2L, count.of(deposit(x = 16.5, y = 16.5, radius = 6.0, depth = 5.0)))
  }

  @Test
  fun `reads only the slabs the body can reach below the ground`() {
    val count = OreDepositCount(config, flat) { chunk ->
      read += chunk
      VoxelChunk(chunk, 32, 32)
    }

    // The ground is at 50 m, so a body 5 m down with a 2.7 m half-height lies in the 32-64 m slab only.
    count.of(deposit(x = 16.5, y = 16.5, radius = 6.0, depth = 5.0))

    assertEquals(setOf(1), read.map { it.z }.toSet())
  }

  private fun deposit(x: Double, y: Double, radius: Double, depth: Double): OreDeposit {
    return OreDeposit(
      id = 1L, x = x, y = y, radius = radius, depth = depth,
      type = ResourceType.IRON, yields = ResourceType.IRON, expectedVoxels = 10.0,
    )
  }
}
