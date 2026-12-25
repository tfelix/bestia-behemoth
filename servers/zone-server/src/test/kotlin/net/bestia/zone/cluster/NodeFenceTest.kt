package net.bestia.zone.cluster

import io.micrometer.core.instrument.simple.SimpleMeterRegistry
import net.bestia.zone.persistence.AsyncJobExecutor
import net.bestia.zone.persistence.WriteFence.State
import org.junit.jupiter.api.AfterEach
import java.time.Duration
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class NodeFenceTest {

  private var nanos = 0L
  private val jobs = AsyncJobExecutor(workerCount = 1)

  private fun fence(registration: Boolean = true): NodeFence {
    return NodeFence(ClusterConfig(nodeRegistration = registration), jobs, SimpleMeterRegistry()) { nanos }
  }

  private fun pass(time: Duration) {
    nanos += time.toNanos()
  }

  @AfterEach
  fun stop() {
    jobs.shutdown(timeoutSeconds = 0)
  }

  @Test
  fun `a heartbeat that is overdue pauses the node, and the next one lets it go on`() {
    val fence = fence()

    pass(Duration.ofSeconds(3))
    assertEquals(State.OPEN, fence.state())

    pass(Duration.ofSeconds(2))
    assertEquals(State.PAUSED, fence.state())

    fence.proofRenewed()
    assertEquals(State.OPEN, fence.state())
  }

  @Test
  fun `a short database hang holds back the writes, a long one the world too`() {
    val fence = fence()

    pass(Duration.ofSeconds(5))
    assertEquals(State.PAUSED, fence.state())
    assertFalse(fence.haltsWorld())

    pass(Duration.ofSeconds(6))
    assertTrue(fence.haltsWorld())

    fence.proofRenewed()
    assertFalse(fence.haltsWorld())
  }

  @Test
  fun `the node stops writing before a new start may take its id`() {
    val config = ClusterConfig()

    assertTrue(config.fenceAfter < config.takeoverObservation)
  }

  @Test
  fun `a lost node id is final and is announced once`() {
    val fence = fence()
    val told = AtomicInteger()
    fence.onLost { told.incrementAndGet() }

    fence.lose()
    fence.lose()
    fence.proofRenewed()

    assertEquals(State.LOST, fence.state())
    assertTrue(fence.haltsWorld())
    assertEquals(1, told.get())
  }

  @Test
  fun `a node that registers nowhere is never paused`() {
    val fence = fence(registration = false)

    pass(Duration.ofHours(1))

    assertEquals(State.OPEN, fence.state())
  }

  @Test
  fun `a write waits out a pause`() {
    val fence = fence()
    pass(Duration.ofSeconds(5))
    val written = CountDownLatch(1)

    jobs.submit(key = 1L) { written.countDown() }

    assertFalse(written.await(400, TimeUnit.MILLISECONDS), "nothing is written while the node is paused")
    fence.proofRenewed()
    assertTrue(written.await(2, TimeUnit.SECONDS))
  }

  @Test
  fun `a lost node writes nothing more`() {
    val fence = fence()
    fence.lose()
    val written = CountDownLatch(1)

    jobs.submit(key = 1L) { written.countDown() }
    jobs.awaitPending(key = 1L)

    assertEquals(1L, written.count)
  }
}
