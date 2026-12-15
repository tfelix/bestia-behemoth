package net.bestia.zone.persistence

import io.mockk.every
import io.mockk.mockk
import kotlin.test.Test
import kotlin.test.assertEquals

class EntityRowEpochTest {

  private class Snapshot(override val entityId: Long) : EntitySnapshot

  private val repository = mockk<PersistedEntityRepository>()

  @Test
  fun `a save below the stored epoch gets no row, an equal or higher one does and leaves its epoch`() {
    val takenOver = PersistedEntity(entityId = 1, kind = "test").also { it.epoch = 2 }
    val stillOurs = PersistedEntity(entityId = 2, kind = "test").also { it.epoch = 1 }
    every { repository.lockAllByEntityIdIn(listOf(1L, 2L, 3L)) } returns listOf(takenOver, stillOurs)

    val rows = repository.rowsToWrite(
      kind = "test",
      snapshots = listOf(Snapshot(1), Snapshot(2), Snapshot(3)),
      epochs = SnapshotEpochs(mapOf(1L to 1L, 2L to 4L)),
    )

    assertEquals(listOf(2L, 3L), rows.map { (snapshot, _) -> snapshot.entityId })
    assertEquals(listOf(4L, 0L), rows.map { (_, row) -> row.epoch })
    assertEquals(2, takenOver.epoch)
  }
}
