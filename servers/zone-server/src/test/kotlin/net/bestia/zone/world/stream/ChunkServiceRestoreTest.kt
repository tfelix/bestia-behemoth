package net.bestia.zone.world.stream

import io.mockk.every
import io.mockk.mockk
import net.bestia.worldgen.core.ChunkPos
import net.bestia.worldgen.core.FloatLayer
import net.bestia.worldgen.core.LayerId
import net.bestia.worldgen.core.WorldConfig
import net.bestia.worldgen.pipeline.GeneratedWorld
import net.bestia.worldgen.pipeline.TestWorlds
import net.bestia.worldgen.voxel.CarveBrush
import net.bestia.zone.world.WorldService
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue
import net.bestia.zone.world.persistence.PersistedChunkEdit

/** Edits taken from one [ChunkService] and restored into a fresh one, as a restart does through the database. */
class ChunkServiceRestoreTest {

  private fun newService(
    settings: ChunkStreamConfig = ChunkStreamConfig(),
    workers: ChunkWorkers = ChunkWorkers(settings),
  ): ChunkService {
    val worldService: WorldService = mockk {
      every { generated } returns world
      every { config } returns world.config
      every { isLoaded } returns true
    }
    return ChunkService(worldService, settings, workers)
  }

  /** Solid rock: a few voxels under the world's highest ground. */
  private fun carveUnderThePeak(service: ChunkService, radius: Double = CARVE_RADIUS): Set<ChunkPos> {
    val elevation = world.world.layers.require<FloatLayer>(LayerId.ELEVATION)
    val region = elevation.region
    var bestX = region.minX
    var bestY = region.minY
    for (cellY in region.minY..region.maxY) {
      for (cellX in region.minX..region.maxX) {
        if (elevation[cellX, cellY] > elevation[bestX, bestY]) {
          bestX = cellX
          bestY = cellY
        }
      }
    }

    val metresPerCell = world.config.baseResolution.metresPerCell
    val voxelX = (bestX * metresPerCell / world.config.voxelSize).toLong()
    val voxelY = (bestY * metresPerCell / world.config.voxelSize).toLong()
    val voxelZ = (service.surfaceElevationAt(voxelX, voxelY)!! / world.config.voxelSize).toLong() - DEPTH

    val result = service.carve(CarveBrush.sphere(voxelX + 0.5, voxelY + 0.5, voxelZ + 0.5, radius))
    assertTrue(result.voxels.isNotEmpty(), "nothing was carved under the peak at voxel z $voxelZ")

    return result.chunks
  }

  /** Through the row and back, so the test covers what the database actually stores. */
  private fun throughTheTable(saved: ChunkService.SavedEdit): ChunkService.SavedEdit {
    return PersistedChunkEdit.of(saved, worldShapeVersion = 1L, pipelineVersion = 2L).toSavedEdit()
  }

  @Test
  fun `a restored chunk reads, revises and is offered as it was before the restart`() {
    val before = newService()
    val carved = carveUnderThePeak(before)

    val saved = before.drainUnsaved()
    assertEquals(carved, saved.map { it.chunk }.toSet())

    val after = newService()
    saved.map(::throughTheTable).forEach(after::restore)

    for (chunk in carved) {
      assertContentEquals(before.merged(chunk).blocks, after.merged(chunk).blocks)
      assertContentEquals(before.merged(chunk).occupancy, after.merged(chunk).occupancy)
      assertEquals(before.revisionOf(chunk), after.revisionOf(chunk))
      assertContentEquals(before.surfaceSlabsOf(chunk), after.surfaceSlabsOf(chunk))
    }
    assertEquals(emptyList(), after.drainUnsaved(), "a restored chunk is already saved")
  }

  @Test
  fun `the ground around a player gets its walk table before restored ground does`() {
    val before = newService()
    val carved = carveUnderThePeak(before)
    val after = newService(ChunkStreamConfig(derivedRebuildsPerTick = 1), ChunkWorkers(pool = null))
    before.drainUnsaved().map(::throughTheTable).forEach(after::restore)
    val aroundPlayer = FAR_FROM_THE_PEAK.first { it !in carved }
    after.derived().track(aroundPlayer)

    after.rebuildDerived()
    assertEquals(listOf(aroundPlayer), (carved + aroundPlayer).filter(after.derived()::isTracked))

    repeat(carved.size) { after.rebuildDerived() }
    assertTrue(carved.all(after.derived()::isTracked), "a bestia at work there needs its floor")
  }

  @Test
  fun `a chunk already read takes a saved edit in and is sent whole`() {
    val before = newService()
    val carved = carveUnderThePeak(before)
    val saved = before.drainUnsaved().map(::throughTheTable)

    val running = newService()
    carved.forEach { running.merged(it) }
    carved.forEach { running.encodedOf(it) }

    assertTrue(saved.all(running::adopt))

    for (chunk in carved) {
      assertContentEquals(before.merged(chunk).occupancy, running.merged(chunk).occupancy)
      assertEquals(before.revisionOf(chunk), running.encodedOf(chunk).revision)
    }
    val whole = running.drainChanges().filter { it.whole }
    assertEquals(carved, whole.map { it.chunk }.toSet())
    assertTrue(whole.all { it.fromRevision == 0 && it.toRevision == before.revisionOf(it.chunk) })
    assertEquals(emptyList(), running.drainUnsaved(), "an adopted chunk is already saved")
  }

  @Test
  fun `a saved edit that is not newer changes nothing`() {
    val before = newService()
    carveUnderThePeak(before)
    val saved = before.drainUnsaved()
    val running = newService()
    saved.forEach(running::adopt)
    running.drainChanges()

    assertTrue(saved.none(running::adopt))
    assertEquals(emptyList(), running.drainChanges())
  }

  @Test
  fun `a chunk with unsaved edits refuses a newer saved edit`() {
    val service = newService()
    val chunk = carveUnderThePeak(service).first()
    val saved = newService().also { carveUnderThePeak(it) }.drainUnsaved().first { it.chunk == chunk }

    assertFailsWith<IllegalStateException> { service.adopt(saved.copy(revision = service.revisionOf(chunk) + 1)) }
  }

  /** The ground went to another node, which dug on, and came back. */
  @Test
  fun `a chunk whose edits are saved takes in what another node dug since`() {
    val first = newService()
    carveUnderThePeak(first)
    val saved = first.drainUnsaved().map(::throughTheTable)

    val second = newService()
    saved.forEach(second::adopt)
    val dugOn = carveUnderThePeak(second, radius = CARVE_RADIUS + 1)
    val savedSince = second.drainUnsaved().map(::throughTheTable)

    assertTrue(savedSince.all(first::adopt))
    for (chunk in dugOn) {
      assertContentEquals(second.merged(chunk).occupancy, first.merged(chunk).occupancy)
      assertEquals(second.revisionOf(chunk), first.revisionOf(chunk))
    }
  }

  @Test
  fun `each edited chunk is handed over once until it changes again`() {
    val service = newService()
    carveUnderThePeak(service)

    assertTrue(service.drainUnsaved().isNotEmpty())
    assertEquals(emptyList(), service.drainUnsaved())
  }

  @Test
  fun `a listener that registers late still hears of every edited chunk`() {
    val before = newService()
    val carved = carveUnderThePeak(before)
    val after = newService()
    before.drainUnsaved().forEach(after::restore)

    val heard = HashSet<ChunkPos>()
    after.onChunkChanged { heard.add(it) }

    assertEquals(carved, heard)
  }

  private companion object {
    val FAR_FROM_THE_PEAK = listOf(ChunkPos(0, 0, 0), ChunkPos(5, 5, 0))
    const val DEPTH = 6
    const val CARVE_RADIUS = CarveBrush.MIN_RADIUS + 0.4

    val world: GeneratedWorld
      get() {
        return TestWorlds.get(WorldConfig(seed = 9001L, widthCells = 48, heightCells = 48))
      }
  }
}
