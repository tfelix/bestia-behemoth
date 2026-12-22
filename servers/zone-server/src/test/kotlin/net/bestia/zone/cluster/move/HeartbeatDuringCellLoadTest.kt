package net.bestia.zone.cluster.move

import io.micrometer.core.instrument.simple.SimpleMeterRegistry
import io.mockk.every
import io.mockk.mockk
import net.bestia.zone.cluster.CellLoad
import net.bestia.zone.cluster.CellTable
import net.bestia.zone.cluster.ClusterConfig
import net.bestia.zone.cluster.FakeCellOwnerStore
import net.bestia.zone.cluster.NodeFence
import net.bestia.zone.cluster.NodeHeartbeat
import net.bestia.zone.cluster.NodeRegistration
import net.bestia.zone.cluster.OwnedCells
import net.bestia.zone.cluster.WorldCells
import net.bestia.zone.cluster.link.LinkPeer
import net.bestia.zone.cluster.link.LinkSelf
import net.bestia.zone.config.ZoneConfig
import net.bestia.zone.ecs.core.World
import net.bestia.zone.ecs.core.WorldView
import net.bestia.zone.geometry.CellSet
import net.bestia.zone.persistence.Rehydration
import net.bestia.zone.persistence.WriteFence
import org.awaitility.Awaitility.await
import org.junit.jupiter.api.AfterEach
import org.springframework.beans.factory.ObjectProvider
import java.time.Duration
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import kotlin.test.Test

/**
 * A load of cells waits for the tick, the tick stands still without a fresh heartbeat, so the heartbeat must not
 * wait for the load. Here every load takes longer than the fence allows a heartbeat to be late.
 */
class HeartbeatDuringCellLoadTest {

  private val config = ClusterConfig(
    heartbeatInterval = Duration.ofMillis(20),
    fenceAfter = Duration.ofMillis(200),
    takeoverObservation = Duration.ofMillis(400),
  )
  private val meters = SimpleMeterRegistry()
  private val fence = NodeFence(config, mockk(relaxed = true), meters)

  private val tick = Executors.newSingleThreadExecutor()
  private val world = mockk<WorldView> {
    every { post(any()) } answers {
      val task = firstArg<World.() -> Unit>()
      tick.execute {
        // As ZoneEngine does: a node that is fenced runs no posted work either.
        while (fence.state() != WriteFence.State.OPEN) Thread.sleep(5)
        task(mockk())
      }
    }
  }

  private val isLoading = CountDownLatch(1)
  private val cellLoad = mockk<CellLoad> {
    every { read(any()) } answers {
      isLoading.countDown()
      Thread.sleep(config.fenceAfter.multipliedBy(2).toMillis())
      Rehydration.NOTHING
    }
  }

  private val store = FakeCellOwnerStore()
  private val zone = ZoneConfig(bestiaBaseSlotCount = 1, bestiaMaxSlotCount = 1, jwtAuthSecretKey = "secret", shardId = HERE)
  private val table = CellTable(store, zone, config, meters)
  private val worldCells = mockk<WorldCells> { every { count } returns CELLS }
  private val owned = OwnedCells(worldCells)
  private val self = mockk<LinkSelf> { every { nodeId } returns HERE }
  private val adoption = CellAdoption(table, owned, worldCells, cellLoad, world, self, config, meters)

  private val heartbeat = NodeHeartbeat(
    registration = mockk<NodeRegistration>(relaxed = true) { every { isSuperseded } returns false },
    leases = mockk(relaxed = true),
    peers = mockk(relaxed = true),
    config = config,
    fence = fence,
    cells = table,
    adoption = mockk<ObjectProvider<CellAdoption>> { every { ifAvailable } returns adoption },
  )

  init {
    store.claimUnowned(CELLS, THERE)
    store.give(setOf(0), THERE, HERE)
    table.refresh()
    owned.take(table.cellsOf(HERE), CELLS)
    adoption.booted()
  }

  @AfterEach
  fun stop() {
    heartbeat.stop()
    tick.shutdownNow()
  }

  @Test
  fun `cells the heartbeat finds are loaded while it goes on`() {
    store.give(setOf(GIVEN_CELL), THERE, HERE)

    heartbeat.start()

    awaitTheCell()
  }

  @Test
  fun `the heartbeat goes on while cells are loaded that another node told of`() {
    store.give(setOf(GIVEN_CELL), THERE, HERE)
    adoption.answer(LinkPeer(THERE, incarnation = 1), CellAdoption.GIVEN)
    isLoading.await()

    heartbeat.start()

    awaitTheCell()
  }

  private fun awaitTheCell() {
    await().atMost(WAIT).until { owned.current() == CellSet.Of(setOf(0, GIVEN_CELL)) }
  }

  private companion object {
    const val HERE = 3
    const val THERE = 4

    const val CELLS = 4
    const val GIVEN_CELL = 1

    val WAIT: Duration = Duration.ofSeconds(5)
  }
}
