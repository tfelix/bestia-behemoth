package net.bestia.worldgen.derived

import net.bestia.worldgen.core.ChunkPos
import net.bestia.worldgen.voxel.BlockType
import net.bestia.worldgen.voxel.Occupancy
import net.bestia.worldgen.voxel.VoxelChunk
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** Hand-made chunks for the layers a mask answers without a bit per voxel. Generated ground is in `ChunkColumnReferenceTest`. */
class SightMaskTest {

  @Test
  fun `open air and solid rock need no bits`() {
    val air = SightMask.of(chunkOf { _, _, _ -> false })
    val rock = SightMask.of(chunkOf { _, _, _ -> true })

    assertEquals(0, air.voxelBytes)
    assertEquals(0, rock.voxelBytes)
    assertFalse(air.blocks(3, 3, 3))
    assertTrue(rock.blocks(3, 3, 3))
    assertFalse(rock.blocks(3, 3, HEIGHT), "out of the chunk reads as clear")
    assertFalse(rock.blocks(-1, 3, 3), "out of the chunk reads as clear")
  }

  @Test
  fun `level ground blocks up to its surface and no further`() {
    assertAnswers { _, _, z -> z < 9 }
  }

  @Test
  fun `a slope, a roof over open air and a floor under it`() {
    assertAnswers { x, y, z -> z < 4 + (x + y) / 2 }
    assertAnswers { _, _, z -> z >= 9 }
    assertAnswers { x, _, z -> z < 5 || z >= 20 || x == 2 }
    assertAnswers { x, y, z -> x == 0 && y == 0 && z == HEIGHT - 1 }
    assertAnswers { x, y, z -> x != 7 || y != 7 || z != 0 }
  }

  @Test
  fun `a built block stands above the ground it was built on`() {
    val built = StructureCells.Builder(SIZE)
      .add(5, 6, 14, Occupancy.FULL, Edges.NONE)
      .add(1, 1, 13, Occupancy.EMPTY, Edges.X_PLUS)
      .build()

    val mask = SightMask.of(chunkOf { _, _, z -> z < 9 }, built)

    assertTrue(mask.blocks(5, 6, 14))
    assertFalse(mask.blocks(5, 6, 13))
    assertFalse(mask.blocks(5, 6, 15))
    assertTrue(mask.blocks(5, 6, 8))
    assertEquals(Edges.X_PLUS, mask.wallsAt(1, 1, 13))
  }

  private fun assertAnswers(isRock: (x: Int, y: Int, z: Int) -> Boolean) {
    val mask = SightMask.of(chunkOf(isRock))

    for (y in 0 until SIZE) {
      for (x in 0 until SIZE) {
        for (z in 0 until HEIGHT) assertEquals(isRock(x, y, z), mask.blocks(x, y, z), "voxel ($x, $y, $z)")
      }
    }
  }

  private fun chunkOf(isRock: (x: Int, y: Int, z: Int) -> Boolean): VoxelChunk {
    val chunk = VoxelChunk(ChunkPos(0, 0, 0), SIZE, HEIGHT)
    for (y in 0 until SIZE) {
      for (x in 0 until SIZE) {
        for (z in 0 until HEIGHT) if (isRock(x, y, z)) chunk[x, y, z] = BlockType.GRANITE
      }
    }
    return chunk
  }

  private companion object {
    const val SIZE = 8
    const val HEIGHT = 24
  }
}
