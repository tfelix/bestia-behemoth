package net.bestia.zone.treasure

import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import net.bestia.zone.treasure.persistence.RelicRecord
import net.bestia.zone.treasure.persistence.RelicRecordRepository
import org.junit.jupiter.api.Test

class TreasureInstanceDependentsTest {

  private val relicRecords = mockk<RelicRecordRepository>(relaxed = true) {
    every { findAllById(any()) } returns listOf(RelicRecord(COPY, BLADE))
  }
  private val lostRelics = mockk<LostRelics>(relaxed = true)
  private val dependents = TreasureInstanceDependents(mockk(relaxed = true), mockk(relaxed = true), relicRecords, mockk(relaxed = true), lostRelics)

  @Test
  fun `a destroyed relic is lost again`() {
    dependents.deleteFor(listOf(COPY, OTHER_ITEM))

    verify { relicRecords.deleteAll(match<Iterable<RelicRecord>> { it.single().itemInstanceId == COPY }) }
    verify(exactly = 1) { lostRelics.lose(BLADE) }
  }

  private companion object {
    const val COPY = 77L
    const val OTHER_ITEM = 78L
    const val BLADE = 3
  }
}
