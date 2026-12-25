package net.bestia.zone.item.mining.deposit

import io.mockk.every
import io.mockk.mockk
import io.mockk.slot
import io.mockk.verify
import net.bestia.worldgen.core.ChunkPos
import net.bestia.worldgen.resource.ResourceType
import net.bestia.worldgen.voxel.BlockType
import net.bestia.worldgen.voxel.Occupancy
import net.bestia.zone.item.persistence.PersistedOreDeposit
import net.bestia.zone.item.persistence.PersistedOreDepositRepository
import net.bestia.zone.persistence.AsyncJobExecutor
import net.bestia.zone.world.WorldService
import net.bestia.zone.world.persistence.PersistedWorld
import net.bestia.zone.world.stream.ChunkService
import net.bestia.zone.world.stream.ChunkWorkers
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import java.time.Instant
import java.util.concurrent.Executor

class OreDepositLedgerTest {

  private val deposit = OreDeposit(
    id = 42L, x = 100.0, y = 100.0, radius = 20.0, depth = 10.0,
    type = ResourceType.IRON, yields = ResourceType.IRON, expectedVoxels = 50.0,
  )
  private val deposits = mockk<OreDeposits> {
    every { depositAt(any(), any()) } answers {
      deposit.takeIf { it.covers(firstArg(), secondArg()) }
    }
    every { byId(42L) } returns deposit
    every { byId(neq(42L)) } returns null
  }

  private val census = mockk<OreDepositCensus> { every { count(deposit) } returns 3L }

  // Jobs wait here until the test runs them, as a busy worker pool would make them wait.
  private val pending = ArrayList<Runnable>()
  private val workers = ChunkWorkers(Executor { pending += it })
  private val worldService = mockk<WorldService> {
    every { config } returns WORLD.toWorldConfig()
    every { record } returns WORLD
  }
  private val repository = mockk<PersistedOreDepositRepository>(relaxed = true)
  private val asyncJobExecutor = mockk<AsyncJobExecutor> {
    every { submit(any(), any()) } answers { secondArg<() -> Unit>().invoke() }
  }

  private val ledger = OreDepositLedger(deposits, census, workers, worldService, repository, asyncJobExecutor)

  @Test
  fun `only ore taken out whole counts, and only inside a body`() {
    ledger.record(carve(ore(100, 100), ore(101, 100, whole = false), ore(500, 500), rock(100, 101)))
    finishCounts()

    assertEquals(1.0 / 3, ledger.minedShare(deposit), 1e-9)
  }

  @Test
  fun `a body is exhausted once its last counted block is gone, and not before it is counted`() {
    ledger.record(carve(ore(100, 100), ore(101, 100)))
    assertFalse(ledger.isExhausted(42L), "nothing is exhausted before the count is in")

    finishCounts()
    assertFalse(ledger.isExhausted(42L))

    ledger.record(carve(ore(102, 100)))
    assertTrue(ledger.isExhausted(42L))
    assertEquals(1.0, ledger.minedShare(deposit))
  }

  @Test
  fun `the share reads against the tonnage until the count is in`() {
    ledger.record(carve(ore(100, 100), ore(101, 100)))

    assertEquals(2.0 / 50.0, ledger.minedShare(deposit), 1e-9)
  }

  @Test
  fun `one count per body, however many carves arrive before it is in`() {
    ledger.record(carve(ore(100, 100)))
    ledger.record(carve(ore(101, 100)))
    finishCounts()

    verify(exactly = 1) { census.count(deposit) }
  }

  @Test
  fun `a body nobody dug is not touched and costs no count`() {
    assertTrue(ledger.touched().isEmpty())
    assertEquals(0.0, ledger.minedShare(deposit))

    verify(exactly = 0) { census.count(any()) }
  }

  @Test
  fun `changed tallies are written with the world's versions, once`() {
    val saved = slot<Iterable<PersistedOreDeposit>>()
    every { repository.saveAll(capture(saved)) } answers { firstArg() }

    ledger.record(carve(ore(100, 100)))

    assertEquals(1, ledger.flushDirty())
    val row = saved.captured.single()
    assertEquals(42L, row.depositId)
    assertEquals(1L, row.mined)
    assertEquals(WORLD.shapeVersion, row.worldShapeVersion)
    assertEquals(0, ledger.flushDirty(), "nothing changed since")
  }

  @Test
  fun `a tally the database refused is written by the next flush`() {
    every { repository.saveAll(any<Iterable<PersistedOreDeposit>>()) } throws
      IllegalStateException("database away") andThenAnswer { firstArg() }
    ledger.record(carve(ore(100, 100)))

    assertThrows<IllegalStateException> { ledger.flushDirty() }

    assertEquals(1, ledger.flushDirty())
    assertEquals(0, ledger.flushDirty(), "it is written now")
  }

  @Test
  fun `restoring keeps this world's tallies and drops another's`() {
    val current = PersistedOreDeposit(42L, mined = 3, total = 3, WORLD.shapeVersion, WORLD.pipelineVersion)
    val stale = PersistedOreDeposit(7L, mined = 1, total = 9, WORLD.shapeVersion + 1, WORLD.pipelineVersion)
    every { repository.findAll() } returns listOf(current, stale)

    ledger.restoreAll()

    assertTrue(ledger.isExhausted(42L))
    verify { repository.deleteAll(listOf(stale)) }
  }

  private fun finishCounts() {
    pending.forEach { it.run() }
    pending.clear()
    workers.drain()
  }

  private fun carve(vararg voxels: ChunkService.CarvedVoxel): ChunkService.CarveResult {
    return ChunkService.CarveResult(voxels.toList(), emptySet())
  }

  private fun ore(x: Long, y: Long, whole: Boolean = true): ChunkService.CarvedVoxel {
    return voxel(x, y, BlockType.ORE_IRON_SMALL, whole)
  }

  private fun rock(x: Long, y: Long): ChunkService.CarvedVoxel {
    return voxel(x, y, BlockType.STONE, whole = true)
  }

  private fun voxel(x: Long, y: Long, block: BlockType, whole: Boolean): ChunkService.CarvedVoxel {
    val remaining = if (whole) Occupancy.EMPTY else Occupancy.FULL / 2

    return ChunkService.CarvedVoxel(ChunkPos(0, 0, 0), x, y, 5, block, Occupancy.FULL, remaining)
  }

  private companion object {
    val WORLD = PersistedWorld(
      name = "test",
      seed = 1L,
      widthCells = 64,
      heightCells = 64,
      cellSizeMetres = 1_000.0,
      chunkSize = 32,
      chunkHeight = 32,
      voxelSizeMetres = 1.0,
      seaLevelMetres = 0.0,
      wrapX = false,
      wrapY = false,
      pipelineVersion = 1L,
      blockPaletteVersion = 1L,
      chunkFormatVersion = 1,
      shapeVersion = 1L,
      createdAt = Instant.EPOCH,
    )
  }
}
