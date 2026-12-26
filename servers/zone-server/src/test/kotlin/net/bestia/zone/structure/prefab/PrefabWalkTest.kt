package net.bestia.zone.structure.prefab

import io.mockk.every
import io.mockk.mockk
import net.bestia.worldgen.core.ChunkPos
import net.bestia.worldgen.core.WorldConfig
import net.bestia.worldgen.derived.AgentProfile
import net.bestia.worldgen.derived.DerivedStore
import net.bestia.worldgen.voxel.BlockType
import net.bestia.worldgen.voxel.VoxelChunk
import net.bestia.zone.geometry.Vec3L
import net.bestia.zone.structure.StructureCellIndex
import net.bestia.zone.structure.StructurePieceCatalogue
import net.bestia.zone.world.stream.ChunkService
import net.bestia.zone.world.stream.ChunkWalkQuery
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** A real prefab set down on flat ground the way the world sets a town building, in each of its four turns. */
class PrefabWalkTest {

  private val world = WorldConfig(seed = 1L)
  private val pieces = StructurePieceCatalogue().apply { load() }
  private val cottage = BuildingPrefabCatalogue(pieces).apply { load() }.of(COTTAGE)

  /** Flat sand stood on at 1. */
  private val ground = VoxelChunk(ChunkPos(0, 0, 0), world.chunkSize, world.chunkHeight).apply {
    for (y in 0 until world.chunkSize) {
      for (x in 0 until world.chunkSize) this[x, y, 0] = BlockType.SAND
    }
  }

  @ParameterizedTest
  @ValueSource(ints = [0, 1, 2, 3])
  fun `the door lets you in and the wall beside it does not`(turns: Int) {
    val built = PrefabPlacement.cellsOf(cottage, pieces, ORIGIN, turns)
    val index = StructureCellIndex(world, generated = { built }) { it }
    val walk = query(index)

    val door = cottage.prefab.doorX
    for (x in door until door + DOORWAY_WIDTH) {
      val inside = PrefabPlacement.pointOf(ORIGIN, x, 0, 0, turns)
      val doorstep = PrefabPlacement.pointOf(ORIGIN, x, -1, 0, turns)
      assertTrue(walk.canStep(doorstep, inside), "in through the door at $x")
      assertTrue(walk.canStep(inside, doorstep), "out through the door at $x")
      assertTrue(index.isFilled(inside.x, inside.y, inside.z + ROOF_HEIGHT), "a roof over the doorway's inside at $x")
    }

    for (x in listOf(door - 1, door + DOORWAY_WIDTH)) {
      val besideInside = PrefabPlacement.pointOf(ORIGIN, x, 0, 0, turns)
      val besideOutside = PrefabPlacement.pointOf(ORIGIN, x, -1, 0, turns)
      assertFalse(walk.canStep(besideOutside, besideInside), "through the wall beside the door at $x")
    }

    val back = PrefabPlacement.pointOf(ORIGIN, 1, cottage.prefab.depth - 1, 0, turns)
    val behind = PrefabPlacement.pointOf(ORIGIN, 1, cottage.prefab.depth, 0, turns)
    assertFalse(walk.canStep(behind, back), "through the back wall")
  }

  private fun query(index: StructureCellIndex): ChunkWalkQuery {
    val derived = DerivedStore(
      voxels = { if (it == ground.chunk) ground else VoxelChunk(it, world.chunkSize, world.chunkHeight) },
      agent = AgentProfile.forMaxSlope(world.voxelSize, 60.0),
      structures = index::cellsOf
    )
    derived.track(ground.chunk)
    derived.rebuildAll()

    val service = mockk<ChunkService> {
      every { isReady } returns true
      every { config } returns world
      every { derived() } returns derived
      every { normalise(any()) } answers { firstArg() }
    }

    return ChunkWalkQuery(service)
  }

  private companion object {
    const val COTTAGE = 1

    /** Cells across that a doorway is open. */
    const val DOORWAY_WIDTH = 2

    /** Mid-chunk, so the cottage stays inside the one chunk whichever way it turns. */
    val ORIGIN = Vec3L(15, 15, 1)

    /** A one-storey prefab's roof lies on its walls, three metres up. */
    const val ROOF_HEIGHT = 3L
  }
}
