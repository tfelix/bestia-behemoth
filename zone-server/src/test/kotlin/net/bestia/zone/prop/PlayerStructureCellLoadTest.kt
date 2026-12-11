package net.bestia.zone.prop

import net.bestia.zone.cluster.Presence
import net.bestia.zone.cluster.WorldCells
import net.bestia.zone.geometry.CellSet
import net.bestia.zone.persistence.AsyncJobExecutor
import net.bestia.zone.prop.persistence.PlayerStructure
import net.bestia.zone.prop.persistence.PlayerStructureRepository
import net.bestia.zone.entity.StaticEntityKind
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.test.context.ActiveProfiles
import kotlin.test.assertEquals

@SpringBootTest
@ActiveProfiles("no-socket", "test")
class PlayerStructureCellLoadTest {

  @Autowired
  private lateinit var repository: PlayerStructureRepository

  @Autowired
  private lateinit var worldCells: WorldCells

  @Test
  fun `a cell loads the structures of its chunk columns and no others`() {
    val columns = worldCells.columnsOf(CELL)
    val inside = repository.save(structureIn(columns.xs.last, columns.ys.first))
    val outside = repository.save(structureIn(columns.xs.last + 1, columns.ys.first))
    val jobs = AsyncJobExecutor(workerCount = 1)

    try {
      // Its own registry: the context's one is the running zone's.
      val registry = PlayerStructureRegistry(repository, jobs, worldCells)
      registry.loadWithin(CellSet.Of(setOf(CELL)))

      val loaded = registry.all().map { it.id }.toSet()
      assertEquals(setOf(inside.id), loaded intersect setOf(inside.id, outside.id))
    } finally {
      jobs.shutdown()
      // The context's database is shared with other tests of this JVM.
      repository.deleteAll(listOf(inside, outside))
    }
  }

  @Test
  fun `a structure of another cell is elsewhere, a deleted one is gone`() {
    val columns = worldCells.columnsOf(CELL)
    val inside = repository.save(structureIn(columns.xs.first, columns.ys.first))
    val outside = repository.save(structureIn(columns.xs.last + 1, columns.ys.first))
    val jobs = AsyncJobExecutor(workerCount = 1)

    try {
      val registry = PlayerStructureRegistry(repository, jobs, worldCells)
      registry.loadWithin(CellSet.Of(setOf(CELL)))

      assertEquals(Presence.HERE, registry.presenceOf(inside.id))
      assertEquals(Presence.ELSEWHERE, registry.presenceOf(outside.id))
      assertEquals(Presence.GONE, registry.presenceOf(Long.MAX_VALUE))
    } finally {
      jobs.shutdown()
      repository.deleteAll(listOf(inside, outside))
    }
  }

  @Test
  fun `a forgotten structure is elsewhere, its row stays`() {
    val columns = worldCells.columnsOf(CELL)
    val saved = repository.save(structureIn(columns.xs.first, columns.ys.first))
    val jobs = AsyncJobExecutor(workerCount = 1)

    try {
      val registry = PlayerStructureRegistry(repository, jobs, worldCells)
      registry.loadWithin(CellSet.Of(setOf(CELL)))

      registry.forget(listOf(saved.id))

      assertEquals(Presence.ELSEWHERE, registry.presenceOf(saved.id))
      assertEquals(emptyList(), registry.`in`(columns.xs.first, columns.ys.first).filter { it.id == saved.id })
    } finally {
      jobs.shutdown()
      repository.deleteAll(listOf(saved))
    }
  }

  @Test
  fun `a structure that was forgotten with its cell is here again once the cell is read and taken`() {
    val columns = worldCells.columnsOf(CELL)
    val saved = repository.save(structureIn(columns.xs.first, columns.ys.first))
    val jobs = AsyncJobExecutor(workerCount = 1)

    try {
      val registry = PlayerStructureRegistry(repository, jobs, worldCells)
      registry.loadWithin(CellSet.Of(setOf(CELL)))
      registry.forget(listOf(saved.id))

      registry.take(registry.readWithin(CellSet.Of(setOf(CELL))))

      assertEquals(Presence.HERE, registry.presenceOf(saved.id))
      assertEquals(listOf(saved.id), registry.`in`(columns.xs.first, columns.ys.first).map { it.id })
    } finally {
      jobs.shutdown()
      repository.deleteAll(listOf(saved))
    }
  }

  private fun structureIn(chunkX: Int, chunkY: Int): PlayerStructure {
    return PlayerStructure(
      kind = StaticEntityKind.CAMPFIRE,
      ownerMasterId = 1L,
      ownerAccountId = 1L,
      x = chunkX * 32L, y = chunkY * 32L, z = 0L,
      yaw = 0f,
      chunkX = chunkX, chunkY = chunkY,
    )
  }

  private companion object {
    const val CELL = 0
  }
}
