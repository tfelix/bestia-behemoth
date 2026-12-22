package net.bestia.zone.cluster.move

import io.micrometer.core.instrument.simple.SimpleMeterRegistry
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import net.bestia.zone.cluster.CellLoad
import net.bestia.zone.cluster.CellTable
import net.bestia.zone.cluster.CellUnload
import net.bestia.zone.cluster.ClusterConfig
import net.bestia.zone.cluster.FakeCellOwnerStore
import net.bestia.zone.cluster.OwnedCells
import net.bestia.zone.cluster.WorldCells
import net.bestia.zone.cluster.link.LinkPeer
import net.bestia.zone.cluster.link.LinkSelf
import net.bestia.zone.cluster.link.NodeLink
import net.bestia.zone.config.ZoneConfig
import net.bestia.zone.ecs.core.World
import net.bestia.zone.ecs.core.WorldView
import net.bestia.zone.geometry.CellSet
import net.bestia.zone.persistence.AsyncJobExecutor
import net.bestia.zone.persistence.Rehydration
import org.awaitility.Awaitility.await
import java.util.concurrent.CompletableFuture
import java.util.concurrent.CountDownLatch
import kotlin.concurrent.thread
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFails

/** A node's heartbeat looks for cells it was given every two seconds, so also while the node gives some away. */
class CellMoveTest {

  private val store = FakeCellOwnerStore()
  private val worldCells = mockk<WorldCells> { every { count } returns CELLS }
  private val owned = OwnedCells(worldCells)
  private val cellLoad = mockk<CellLoad> { every { read(any()) } returns Rehydration.NOTHING }
  private val unload = mockk<CellUnload> { every { unload(any(), any()) } returns CellUnload.Result(0, 0, 0) }
  private val writes = mockk<AsyncJobExecutor>()
  private val world = mockk<WorldView> { every { post(any()) } answers { firstArg<World.() -> Unit>()(mockk()) } }
  private val self = mockk<LinkSelf> { every { nodeId } returns HERE }
  private val link = mockk<NodeLink> {
    every { connectedPeers() } returns setOf(LinkPeer(THERE, incarnation = 1))
    every { call(any(), any(), any()) } returns CompletableFuture.completedFuture(CellAdoption.YES)
  }
  private val config = ClusterConfig()
  private val meters = SimpleMeterRegistry()
  private val zone = ZoneConfig(bestiaBaseSlotCount = 1, bestiaMaxSlotCount = 1, jwtAuthSecretKey = "secret", shardId = HERE)
  private val table = CellTable(store, zone, config, meters)
  private val adoption = CellAdoption(table, owned, worldCells, cellLoad, world, self, config, meters)
  private val sut = CellMove(store, table, owned, worldCells, unload, adoption, writes, world, link, self, config, meters)

  init {
    store.claimUnowned(CELLS, HERE)
    store.give(setOf(FOREIGN), HERE, THERE)
    table.refresh()
    owned.take(table.cellsOf(HERE), CELLS)
    adoption.booted()
  }

  @Test
  fun `a heartbeat during the move does not take the leaving cells back`() {
    every { writes.awaitAllPending(any()) } answers {
      adoption.adoptGained()
      true
    }

    sut.give(LEAVING, THERE)

    assertEquals(CellSet.Of(setOf(0, 1)), owned.current())
    verify(exactly = 0) { cellLoad.read(any()) }
  }

  @Test
  fun `cells that are not saved in time are loaded again`() {
    every { writes.awaitAllPending(any()) } answers {
      adoption.adoptGained()
      false
    }

    sut.give(LEAVING, THERE)

    assertEquals(CellSet.Of(setOf(0, 1, LEAVING)), owned.current())
    verify(exactly = 1) { cellLoad.read(CellSet.Of(setOf(LEAVING))) }
  }

  @Test
  fun `after a move that failed the heartbeat loads the cells again`() {
    every { unload.unload(any(), any()) } throws IllegalStateException("no room")

    assertFails { sut.give(LEAVING, THERE) }
    adoption.adoptGained()

    assertEquals(CellSet.Of(setOf(0, 1, LEAVING)), owned.current())
  }

  @Test
  fun `cells that were given away can come back`() {
    every { writes.awaitAllPending(any()) } returns true
    sut.give(LEAVING, THERE)

    store.give(setOf(LEAVING), THERE, HERE)
    adoption.adoptGained()

    assertEquals(CellSet.Of(setOf(0, 1, LEAVING)), owned.current())
  }

  @Test
  fun `cells that are being loaded when a move starts bring nothing back that left`() {
    every { writes.awaitAllPending(any()) } returns true
    val isLoading = CountDownLatch(1)
    val mayLoad = CountDownLatch(1)
    every { cellLoad.read(any()) } answers {
      isLoading.countDown()
      mayLoad.await()
      Rehydration.NOTHING
    }
    store.give(setOf(FOREIGN), THERE, HERE)

    val loading = thread { adoption.adoptGained() }
    isLoading.await()
    val moving = thread { sut.give(LEAVING, THERE) }
    await().until { moving.state == Thread.State.BLOCKED || !moving.isAlive }
    mayLoad.countDown()
    loading.join()
    moving.join()

    assertEquals(CellSet.Of(setOf(0, 1, FOREIGN)), owned.current())
  }

  private companion object {
    const val HERE = 3
    const val THERE = 4

    const val CELLS = 4
    const val LEAVING = 2
    const val FOREIGN = 3
  }
}
