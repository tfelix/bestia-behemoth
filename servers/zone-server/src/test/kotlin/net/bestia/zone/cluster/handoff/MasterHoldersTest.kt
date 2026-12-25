package net.bestia.zone.cluster.handoff

import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import net.bestia.zone.cluster.ghost.GhostFeed
import net.bestia.zone.cluster.link.LinkPeer
import net.bestia.zone.cluster.link.LinkTopic
import net.bestia.zone.cluster.link.NodeLink
import net.bestia.zone.ecs.core.testWorld
import net.bestia.zone.identity.ecs.Account
import net.bestia.zone.identity.ecs.Master
import net.bestia.zone.persistence.AsyncJobExecutor
import net.bestia.zone.persistence.EntityWriteBehind
import net.bestia.zone.persistence.PersistAndRemove
import net.bestia.zone.persistence.PersistAndRemoveSystem
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Test
import java.util.concurrent.CompletableFuture
import java.util.concurrent.CountDownLatch
import java.util.concurrent.ExecutionException
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse

/** The one node plays both sides: what it asks its peer, it answers itself. */
class MasterHoldersTest {

  private val jobs = AsyncJobExecutor(workerCount = 1)
  private val writes = CountDownLatch(1)
  private val writeBehind = mockk<EntityWriteBehind>(relaxed = true) {
    every { persist(any(), any(), any(), any(), any()) } answers { jobs.submit(MASTER) { writes.await() } }
  }
  private val world = testWorld()
  private val body = world.createEntity { id ->
    add(id, Master(MASTER))
    add(id, Account(ACCOUNT))
  }
  private val link = mockk<NodeLink> { every { connectedPeers() } returns setOf(LinkPeer(PEER, incarnation = 1L)) }
  private val ghosts = mockk<GhostFeed>(relaxed = true)
  private val leaving = PersistAndRemoveSystem(writeBehind)
  private val sut = MasterHolders(link, world, ghosts, leaving, jobs)

  init {
    every { link.call(PEER, LinkTopic.MASTER_HELD, any()) } answers { sut.answer(LinkPeer(ASKER, incarnation = 1L), thirdArg()) }
  }

  @AfterEach
  fun stop() {
    writes.countDown()
    jobs.shutdown()
  }

  @Test
  fun `a master that stands here is held here`() {
    assertEquals(PEER, ask().get(WAIT_SECONDS, TimeUnit.SECONDS))
    verify { ghosts.showNow(world, ASKER, body) }
  }

  @Test
  fun `a master on its way out is gone for the asker once its last save is written`() {
    world.add(body, PersistAndRemove)

    val answer = ask()

    assertFalse(world.isAlive(body))
    assertAnsweredOnlyOnceWritten(answer)
  }

  @Test
  fun `a master that just left is gone for the asker once its last save is written`() {
    leaving.persistAndRemove(world, listOf(body))

    assertAnsweredOnlyOnceWritten(ask())
  }

  @Test
  fun `a node that does not answer may hold the master`() {
    every { link.call(PEER, LinkTopic.MASTER_HELD, any()) } returns CompletableFuture.failedFuture(TimeoutException())

    assertFailsWith<ExecutionException> { ask().get(WAIT_SECONDS, TimeUnit.SECONDS) }
  }

  private fun assertAnsweredOnlyOnceWritten(answer: CompletableFuture<Int?>) {
    Thread.sleep(SETTLE_MILLIS)
    assertFalse(answer.isDone, "the asker would read the row of an earlier save")

    writes.countDown()
    assertEquals(null, answer.get(WAIT_SECONDS, TimeUnit.SECONDS))
  }

  private fun ask(): CompletableFuture<Int?> {
    val answer = sut.ask(ACCOUNT, MASTER, body)
    // The question is looked at on the tick.
    world.tick(0.05f)

    return answer
  }

  private companion object {
    const val ACCOUNT = 7L
    const val MASTER = 3L
    const val PEER = 31
    const val ASKER = 32
    const val WAIT_SECONDS = 5L
    const val SETTLE_MILLIS = 50L
  }
}
