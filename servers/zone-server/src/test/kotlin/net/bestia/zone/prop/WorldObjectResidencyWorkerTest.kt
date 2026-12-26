package net.bestia.zone.prop

import io.mockk.Runs
import io.mockk.every
import io.mockk.just
import io.mockk.mockk
import net.bestia.worldgen.core.ChunkPos
import net.bestia.worldgen.core.WorldConfig
import net.bestia.zone.aoi.EntityAOIService
import net.bestia.zone.ecs.core.testWorld
import net.bestia.zone.entity.StaticEntityKind
import net.bestia.zone.geometry.Vec3L
import net.bestia.zone.message.ChunkFanOut
import net.bestia.zone.message.SMSG
import net.bestia.zone.world.WorldService
import net.bestia.zone.world.residency.ChunkResidency
import net.bestia.zone.world.stream.ChunkSubscriptionService
import net.bestia.zone.world.stream.ChunkWorkers
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import java.time.Clock
import java.util.concurrent.Executor

class WorldObjectResidencyWorkerTest {

  private val waitingJobs = ArrayDeque<Runnable>()
  private val workers = ChunkWorkers(Executor { waitingJobs.addLast(it) })
  private val chunkResidency = ChunkResidency()
  private val subscriptions = ChunkSubscriptionService(chunkResidency)
  private val generated = OneTreePerColumn(readsGeneratedWorldOnly = true)
  private val placed = OneTreePerColumn(readsGeneratedWorldOnly = false)

  private val residency = WorldObjectResidencyService(
    listOf(generated, placed), PropKindRegistry().also { it.load() }, EntityAOIService(), SendsNothing(), worldService(),
    mockk {
      every { onDepleted(any()) } just Runs
      every { of(any()) } returns null
    },
    subscriptions, chunkResidency, mockk(relaxed = true),
    Clock.systemUTC(), workers
  )

  private class OneTreePerColumn(override val readsGeneratedWorldOnly: Boolean) : WorldObjectSource {
    var askedOnThread: Thread? = null

    override val kinds = setOf(StaticEntityKind.TREE)

    override fun sitesIn(chunk: ChunkPos): List<WorldObjectSite> {
      askedOnThread = Thread.currentThread()
      val propId = (chunk.x.toLong() shl 40) or (chunk.y.toLong() shl 8) or (if (readsGeneratedWorldOnly) 1L else 2L)

      return listOf(
        WorldObjectSite(StaticEntityKind.TREE, propId, Vec3L(chunk.x * 32L, chunk.y * 32L, 64), 0, 80, 0f)
      )
    }
  }

  private class SendsNothing : ChunkFanOut {
    override fun fanOut(accountIds: Collection<Long>, message: SMSG): Int {
      return accountIds.size
    }
  }

  private fun worldService(): WorldService {
    return mockk {
      every { config } returns WorldConfig(seed = 1L, chunkSize = 32, voxelSize = 1.0)
      every { record } returns mockk { every { pipelineVersion } returns 1L }
    }
  }

  private fun runWorkers() {
    val worker = Thread { while (waitingJobs.isNotEmpty()) waitingJobs.removeFirst().run() }
    worker.start()
    worker.join()
    workers.drain()
  }

  @Test
  fun `a column's props stand once the worker has answered, and only the generated ones were asked there`() {
    val world = testWorld()
    subscriptions.markSent(1L, ChunkPos(4, 5, 0))

    residency.drain(world, budget = 8)
    assertEquals(0, residency.residentEntities, "nothing stands before the worker answered")
    assertEquals(1, residency.pending, "the column is still owed")

    runWorkers()
    residency.drain(world, budget = 8)

    assertEquals(2, residency.residentEntities)
    assertEquals(0, residency.pending)
    assertEquals(Thread.currentThread(), placed.askedOnThread, "a source that reads tick state stays on the tick")
    assert(generated.askedOnThread != Thread.currentThread()) { "the generated props were worked out on the tick" }
  }

  @Test
  fun `a column released while the worker is busy never appears`() {
    val world = testWorld()
    subscriptions.markSent(1L, ChunkPos(4, 5, 0))
    residency.drain(world, budget = 8)

    subscriptions.unsend(1L, ChunkPos(4, 5, 0))
    runWorkers()
    residency.drain(world, budget = 8)

    assertEquals(0, residency.residentEntities)
    assertEquals(0, residency.pending)
  }

  @Test
  fun `a column released and held again while the worker is busy appears once`() {
    val world = testWorld()
    subscriptions.markSent(1L, ChunkPos(4, 5, 0))
    residency.drain(world, budget = 8)

    subscriptions.unsend(1L, ChunkPos(4, 5, 0))
    subscriptions.markSent(1L, ChunkPos(4, 5, 0))
    residency.drain(world, budget = 8)
    runWorkers()
    residency.drain(world, budget = 8)

    assertEquals(2, residency.residentEntities)
    assertEquals(1, residency.residentColumns)
    assertEquals(0, residency.pending)
  }
}
