package net.bestia.zone.world.stream

import io.mockk.every
import io.mockk.mockk
import net.bestia.worldgen.core.ChunkPos
import net.bestia.worldgen.core.WorldConfig
import net.bestia.worldgen.pipeline.GeneratedWorld
import net.bestia.worldgen.pipeline.TestWorlds
import net.bestia.worldgen.voxel.CarveBrush
import net.bestia.zone.ecs.core.testWorld
import net.bestia.zone.geometry.Vec3L
import net.bestia.zone.world.WorldService
import org.awaitility.Awaitility.await
import java.time.Duration
import java.util.concurrent.Executor
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Chunks are generated and encoded on workers; the tick only hands out what is ready. */
class ChunkServiceAsyncEncodeTest {

  /** Holds submitted work until the test runs it, so "still on its way" is a state the test can stand in. */
  private val jobs = ArrayDeque<Runnable>()
  private val workers = ChunkWorkers(Executor { jobs.addLast(it) })

  private val worldService: WorldService = mockk {
    every { generated } returns world
    every { config } returns world.config
    every { isLoaded } returns true
  }

  private fun service(settings: ChunkStreamConfig = ChunkStreamConfig()): ChunkService {
    return ChunkService(worldService, settings, workers).also { it.beginTick() }
  }

  private fun runWorkers() {
    while (jobs.isNotEmpty()) jobs.removeFirst().run()
    workers.drain()
  }

  @Test
  fun `a chunk is encoded once however often it is asked for on its way`() {
    val service = service()

    assertNull(service.readyDataMessage(CHUNK))
    assertNull(service.readyDataMessage(CHUNK))

    assertEquals(1, jobs.size)
  }

  @Test
  fun `a finished chunk is served, and is the same payload an inline encode makes`() {
    val service = service()
    service.readyDataMessage(CHUNK)

    runWorkers()

    val ready = assertNotNull(service.readyDataMessage(CHUNK))
    val inline = ChunkService(worldService, ChunkStreamConfig()).dataMessageFor(CHUNK)
    assertContentEquals(inline.payload, ready.payload)
    assertEquals(inline.baseHash, ready.baseHash)
  }

  @Test
  fun `a carve while the chunk is on its way is not overwritten by the stale result`() {
    val service = service()
    val (chunk, brush) = carvable()
    service.readyDataMessage(chunk)

    service.carve(brush)
    runWorkers()

    val ready = assertNotNull(service.readyDataMessage(chunk), "an edited chunk is encoded at once")
    assertEquals(1, ready.revision)
  }

  @Test
  fun `the per-tick budget caps how many chunks start`() {
    val service = service(ChunkStreamConfig(encodesPerTick = 2))

    service.readyDataMessage(ChunkPos(0, 0, 0))
    service.readyDataMessage(ChunkPos(1, 0, 0))
    service.readyDataMessage(ChunkPos(2, 0, 0))
    assertEquals(2, jobs.size)

    service.beginTick()
    service.readyDataMessage(ChunkPos(2, 0, 0))
    assertEquals(3, jobs.size)
  }

  @Test
  fun `real worker threads deliver on the next drain`() {
    val pooled = ChunkWorkers(ChunkStreamConfig(encodeWorkers = 2))
    val service = ChunkService(worldService, ChunkStreamConfig(), pooled).also { it.beginTick() }

    try {
      await().atMost(Duration.ofSeconds(30)).until {
        pooled.drain()
        service.readyDataMessage(CHUNK) != null
      }
    } finally {
      pooled.shutdown()
    }
  }

  /** A chunk and a brush that is sure to remove rock in it: just under the generated ground. */
  private fun carvable(): Pair<ChunkPos, CarveBrush> {
    val size = config.chunkSize.toLong()
    val voxelX = 40L
    val voxelY = 40L
    val column = ChunkPos(Math.floorDiv(voxelX, size).toInt(), Math.floorDiv(voxelY, size).toInt(), 0)
    val elevation = world.columns.heights(column, 0)[Math.floorMod(voxelX, size).toInt(), Math.floorMod(voxelY, size).toInt()]
    val voxelZ = config.voxelZOf(elevation - 10.0)

    val chunk = ChunkPos(column.x, column.y, Math.floorDiv(voxelZ.toLong(), config.chunkHeight.toLong()).toInt())
    val brush = CarveBrush.sphere(voxelX + 0.5, voxelY + 0.5, voxelZ + 0.5, CarveBrush.MIN_RADIUS + 0.4)

    return chunk to brush
  }

  @Test
  fun `a column summary is not known until a worker built it, and is asked for once`() {
    val service = service()

    assertNull(service.summaryIfKnown(CHUNK))
    assertNull(service.summaryIfKnown(CHUNK))
    assertEquals(1, jobs.size)

    runWorkers()

    assertNotNull(service.summaryIfKnown(CHUNK))
    assertEquals(0, service.derived().trackedChunks, "a roof check must not make the tick track a chunk")
  }

  @Test
  fun `the column summary of a dug chunk is answered at once and sees the dig`() {
    val service = service()
    val (chunk, brush) = carvable()
    service.summaryIfKnown(chunk)

    service.carve(brush)
    runWorkers()

    assertNotNull(service.summaryIfKnown(chunk))
    assertEquals(service.derived().summaryOf(chunk), service.summaryIfKnown(chunk))
  }

  @Test
  fun `ground nobody has read is asked for once and known when the worker is done`() {
    val service = service()

    assertFalse(service.isGroundKnownAt(40, 40))
    assertFalse(service.isGroundKnownAt(41, 40))
    assertEquals(1, jobs.size)

    runWorkers()

    assertTrue(service.isGroundKnownAt(40, 40))
    assertEquals(inlineElevationAt(40, 40), service.surfaceElevationAt(40, 40))
  }

  @Test
  fun `the slabs a worker computes bring the ground heights with them`() {
    val service = service()
    val column = ChunkPos(1, 1, 0)
    service.requestSurfaceSlabs(column)
    assertFalse(service.isGroundKnownAt(40, 40), "the column is on a worker already")
    assertEquals(1, jobs.size)

    runWorkers()

    assertTrue(service.isGroundKnownAt(40, 40))
    assertContentEquals(service().surfaceSlabsOf(column), service.cachedSlabsOf(column))
  }

  @Test
  fun `an arrival is ready when a worker has made everything the tick reads there`() {
    val service = service()
    val at = Vec3L(40, 40, 0)
    assertFalse(service.prepareArrival(at))
    assertFalse(service.prepareArrival(at))
    assertEquals(1, jobs.size)

    runWorkers()

    assertTrue(service.prepareArrival(at))
    val z = ChunkCoords.standingZ(config, service.surfaceElevationAt(40, 40)!!)
    val ground = ChunkCoords.chunkOf(config, Vec3L(40, 40, z))
    assertNotNull(service.cachedSlabsOf(ground))
    assertNotNull(service.readyDataMessage(ground))
    assertEquals(0, jobs.size, "nothing is left to make")
  }

  @Test
  fun `a login makes the ground on its own thread and hands it over`() {
    val service = service()

    ArrivalGroundLoader(testWorld(), service).load(Vec3L(40, 40, 0))

    assertTrue(service.isArrivalReady(Vec3L(40, 40, 0)))
    assertEquals(0, jobs.size)
  }

  @Test
  fun `after a restart a worker makes the base of a dug chunk before the tick encodes it`() {
    val (chunk, brush) = carvable()
    val service = restarted(chunk, brush)

    assertNull(service.readyDataMessage(chunk))
    assertEquals(1, jobs.size)
    runWorkers()

    val ready = assertNotNull(service.readyDataMessage(chunk))
    val inline = service().also { it.carve(brush) }.dataMessageFor(chunk)
    assertEquals(1, ready.revision)
    assertContentEquals(inline.payload, ready.payload)
    assertEquals(inline.baseHash, ready.baseHash)
  }

  @Test
  fun `after a restart a worker makes the base of a dug chunk before the tick rebuilds its walkability`() {
    val (chunk, brush) = carvable()
    val service = restarted(chunk, brush)
    service.derived().track(chunk)

    service.rebuildDerived()
    assertEquals(1, jobs.size)
    assertTrue(service.derived().isStale(chunk))
    runWorkers()

    service.rebuildDerived()
    assertEquals(0, jobs.size, "built on the tick, from the edits as they are now")
    assertFalse(service.derived().isStale(chunk))
  }

  private fun restarted(chunk: ChunkPos, brush: CarveBrush): ChunkService {
    val before = service()
    before.carve(brush)
    val saved = before.drainUnsaved().single { it.chunk == chunk }

    return service().also { it.restore(saved) }
  }

  private fun inlineElevationAt(voxelX: Long, voxelY: Long): Double? {
    return service().surfaceElevationAt(voxelX, voxelY)
  }

  private companion object {
    val CHUNK = ChunkPos(1, 1, 0)

    val config = WorldConfig(seed = 9002L, widthCells = 48, heightCells = 48)

    val world: GeneratedWorld
      get() {
        return TestWorlds.get(config)
      }
  }
}
