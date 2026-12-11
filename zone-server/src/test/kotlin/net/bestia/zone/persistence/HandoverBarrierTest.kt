package net.bestia.zone.persistence

import java.util.concurrent.CountDownLatch
import java.util.concurrent.atomic.AtomicInteger
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class HandoverBarrierTest {

  @Test
  fun `the wait covers jobs under every key`() {
    val executor = AsyncJobExecutor(workerCount = 4)
    val done = AtomicInteger()
    repeat(40) { key -> executor.submit(key) { Thread.sleep(2); done.incrementAndGet() } }

    assertTrue(executor.awaitAllPending(timeoutSeconds = 10))
    assertEquals(40, done.get())

    executor.shutdown()
  }

  @Test
  fun `a write that does not finish in time is reported, not ignored`() {
    val executor = AsyncJobExecutor(workerCount = 2)
    val release = CountDownLatch(1)
    executor.submit("stuck") { release.await() }

    assertFalse(executor.awaitAllPending(timeoutSeconds = 1))

    release.countDown()
    executor.shutdown()
  }
}
