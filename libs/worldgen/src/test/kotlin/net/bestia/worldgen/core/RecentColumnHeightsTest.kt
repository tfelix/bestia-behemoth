package net.bestia.worldgen.core

import org.junit.jupiter.api.TestInstance
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertSame

/** An instance per test, because each one counts what was sampled. */
@TestInstance(TestInstance.Lifecycle.PER_METHOD)
class RecentColumnHeightsTest {

  private val sampled = ArrayList<Pair<ChunkPos, Int>>()

  private val source = ChunkColumnSource { chunk, halo ->
    sampled += chunk to halo
    ColumnHeights.build(chunk, SIZE, halo) { localX, localY ->
      (chunk.x * SIZE + localX) * 1_000.0 + chunk.y * SIZE + localY
    }
  }

  private val recent = RecentColumnHeights(source, capacity = 2)

  @Test
  fun `every pass over a column reads the one sampling of it`() {
    val forSlabs = recent.heights(ChunkPos(3, 4), 0)
    val forVoxels = recent.heights(ChunkPos(3, 4, -1), 1)
    val forProps = recent.heights(ChunkPos(3, 4), 0)

    assertEquals(1, sampled.size)
    assertSame(forSlabs, forVoxels)
    assertSame(forSlabs, forProps)
    assertEquals((3 * SIZE - 1) * 1_000.0 + 4 * SIZE + SIZE, forVoxels[-1, SIZE], "the halo is there from the start")
  }

  @Test
  fun `the column asked for longest ago is forgotten first`() {
    recent.heights(ChunkPos(0, 0), 0)
    recent.heights(ChunkPos(1, 0), 0)
    recent.heights(ChunkPos(0, 0), 0)
    recent.heights(ChunkPos(2, 0), 0)
    sampled.clear()

    recent.heights(ChunkPos(0, 0), 0)
    recent.heights(ChunkPos(1, 0), 0)

    assertEquals(listOf(ChunkPos(1, 0)), sampled.map { it.first })
  }

  @Test
  fun `a wider halo is sampled as asked`() {
    recent.heights(ChunkPos(0, 0), 0)

    assertEquals(3, recent.heights(ChunkPos(0, 0), 3).halo)
  }

  private companion object {
    const val SIZE = 4
  }
}
