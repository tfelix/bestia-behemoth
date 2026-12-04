package net.bestia.zone.townworks

import io.mockk.every
import io.mockk.mockk
import io.mockk.slot
import io.mockk.verify
import net.bestia.zone.townworks.persistence.TownWorkDonorRecord
import net.bestia.zone.townworks.persistence.TownWorkDonorRecordRepository
import net.bestia.zone.townworks.persistence.TownWorkRecord
import net.bestia.zone.townworks.persistence.TownWorkRecordRepository
import net.bestia.zone.persistence.AsyncJobExecutor
import net.bestia.zone.world.WorldService
import net.bestia.zone.world.persistence.PersistedWorld
import net.bestia.zone.world.settlement.SettlementFates
import java.time.Instant
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class TownWorksTest {

  // `save` is generic, and a relaxed mock answers a bare Object that cannot be cast back.
  private val workRows = mockk<TownWorkRecordRepository>(relaxed = true) {
    every { findAll() } returns emptyList()
    every { save(any()) } answers { firstArg() }
  }
  private val donorRows = mockk<TownWorkDonorRecordRepository>(relaxed = true) {
    every { findAll() } returns emptyList()
    every { save(any()) } answers { firstArg() }
  }
  private val fell = slot<(Int) -> Unit>()
  private val fates = mockk<SettlementFates> {
    every { onFell(capture(fell)) } returns Unit
    every { hasFallen(any()) } returns false
  }
  private val works = TownWorks(
    workRows,
    donorRows,
    mockk<WorldService> {
      every { record } returns mockk<PersistedWorld> {
        every { shapeVersion } returns SHAPE
        every { pipelineVersion } returns PIPELINE
      }
    },
    // Runs the durable write on the calling thread, so a test can assert on it without waiting.
    mockk<AsyncJobExecutor> { every { submit(any(), any()) } answers { secondArg<() -> Unit>().invoke() } },
    fates,
  )

  @Test
  fun `the plaque names the biggest donors first, and the first giver on a tie`() {
    works.record(TOWN, WORK, 1, "Ada", 500, GOAL, Instant.ofEpochSecond(1))
    works.record(TOWN, WORK, 2, "Bo", 900, GOAL, Instant.ofEpochSecond(2))
    works.record(TOWN, WORK, 3, "Cy", 900, GOAL, Instant.ofEpochSecond(3))
    works.record(TOWN, WORK, 1, "Ada", 500, GOAL, Instant.ofEpochSecond(4))

    assertEquals(listOf("Ada", "Bo"), works.topDonors(TOWN, WORK, 2).map { it.name })
    assertEquals(listOf(1_000L, 900L, 900L), works.topDonors(TOWN, WORK, 5).map { it.coins })
    assertEquals(listOf("Ada", "Bo", "Cy"), works.topDonors(TOWN, WORK, 5).map { it.name })
  }

  @Test
  fun `a fallen town forgets its works and their rows`() {
    works.record(TOWN, WORK, 1, "Ada", GOAL, GOAL, Instant.EPOCH)
    assertTrue(works.isBuilt(TOWN, WORK))

    fell.captured(TOWN)

    assertFalse(works.isBuilt(TOWN, WORK))
    assertEquals(0, works.donatedTo(TOWN, WORK))
    verify { workRows.deleteAllByIdSettlement(TOWN) }
    verify { donorRows.deleteAllByIdSettlement(TOWN) }
  }

  @Test
  fun `a built work stays built when its goal is raised`() {
    every { workRows.findAll() } returns listOf(
      TownWorkRecord(TownWorkRecord.Key(TOWN, WORK), donated = 10, built = true, SHAPE, PIPELINE),
    )

    works.loadAll()

    assertTrue(works.isBuilt(TOWN, WORK))
  }

  @Test
  fun `rows from another world are discarded rather than given to whichever town has that index`() {
    val stale = TownWorkRecord(TownWorkRecord.Key(TOWN, WORK), donated = 10, built = true, SHAPE + 1, PIPELINE)
    val staleDonor = TownWorkDonorRecord(TownWorkDonorRecord.Key(TOWN, WORK, 1), "Ada", 10, Instant.EPOCH, SHAPE + 1, PIPELINE)
    every { workRows.findAll() } returns listOf(stale)
    every { donorRows.findAll() } returns listOf(staleDonor)

    works.loadAll()

    assertFalse(works.isBuilt(TOWN, WORK))
    verify { workRows.deleteAll(listOf(stale)) }
    verify { donorRows.deleteAll(listOf(staleDonor)) }
  }

  @Test
  fun `the books survive a round trip through the rows`() {
    val savedWork = slot<TownWorkRecord>()
    val savedDonor = slot<TownWorkDonorRecord>()
    every { workRows.save(capture(savedWork)) } answers { firstArg() }
    every { donorRows.save(capture(savedDonor)) } answers { firstArg() }
    works.record(TOWN, WORK, 1, "Ada", 700, GOAL, Instant.EPOCH)

    every { workRows.findAll() } returns listOf(savedWork.captured)
    every { donorRows.findAll() } returns listOf(savedDonor.captured)
    val reloaded = TownWorks(workRows, donorRows, mockk {
      every { record } returns mockk<PersistedWorld> {
        every { shapeVersion } returns SHAPE
        every { pipelineVersion } returns PIPELINE
      }
    }, mockk(relaxed = true), fates)
    reloaded.loadAll()

    assertEquals(700, reloaded.donatedTo(TOWN, WORK))
    assertEquals(listOf("Ada"), reloaded.topDonors(TOWN, WORK, 5).map { it.name })
  }

  private companion object {
    const val TOWN = 7
    const val GOAL = 5_000L
    const val SHAPE = 900L
    const val PIPELINE = 700L
    val WORK = TownWork.POST_OFFICE_UPGRADE
  }
}
