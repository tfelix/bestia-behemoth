package net.bestia.zone.world.persistence

import net.bestia.worldgen.core.ChunkPos
import net.bestia.worldgen.store.ChunkEdit
import net.bestia.zone.world.stream.ChunkService
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.test.context.ActiveProfiles
import kotlin.test.assertEquals

@SpringBootTest
@ActiveProfiles("no-socket", "test")
class PersistedChunkEditRepositoryTest {

  @Autowired
  private lateinit var repository: PersistedChunkEditRepository

  @Test
  fun `an area read returns its columns at every height, bounds included`() {
    val inside = listOf(ChunkPos(FAR, FAR, 0), ChunkPos(FAR + 1, FAR + 2, -3))
    val outside = listOf(ChunkPos(FAR - 1, FAR, 0), ChunkPos(FAR, FAR + 3, 0))
    val rows = repository.saveAll((inside + outside).map(::row))

    try {
      val found = repository.findAllByIdChunkXBetweenAndIdChunkYBetween(FAR, FAR + 1, FAR, FAR + 2)

      assertEquals(inside.toSet(), found.map { ChunkPos(it.id.chunkX, it.id.chunkY, it.id.chunkZ) }.toSet())
    } finally {
      // The context's database is shared with other tests of this JVM.
      repository.deleteAll(rows)
    }
  }

  private fun row(chunk: ChunkPos): PersistedChunkEdit {
    val saved = ChunkService.SavedEdit(chunk, revision = 1, ChunkEdit.Delta(LongArray(0)))

    return PersistedChunkEdit.of(saved, worldShapeVersion = 1L, pipelineVersion = 1L)
  }

  private companion object {
    /** Far from any chunk another test edits. */
    const val FAR = 30_000
  }
}
