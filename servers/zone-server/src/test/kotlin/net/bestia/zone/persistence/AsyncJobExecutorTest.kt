package net.bestia.zone.persistence

import net.bestia.zone.message.AccountBacklog
import org.awaitility.Awaitility.await
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference

class AsyncJobExecutorTest {

  @Test
  fun `submit runs the job off the calling thread`() {
    val sut = AsyncJobExecutor(workerCount = 2)
    val callingThread = Thread.currentThread()
    val jobThread = AtomicReference<Thread?>(null)
    val latch = CountDownLatch(1)

    sut.submit(key = 1L) { jobThread.set(Thread.currentThread()); latch.countDown() }

    assertTrue(latch.await(2, TimeUnit.SECONDS))
    assertTrue(jobThread.get() !== callingThread)

    sut.shutdown()
  }

  @Test
  fun `jobs sharing a key run strictly in submission order and never overlap`() {
    val sut = AsyncJobExecutor(workerCount = 4)
    val order = CopyOnWriteArrayList<Int>()
    val latch = CountDownLatch(50)

    for (i in 0 until 50) {
      sut.submit(key = "same-key") {
        order.add(i)
        latch.countDown()
      }
    }

    assertTrue(latch.await(5, TimeUnit.SECONDS))
    assertEquals((0 until 50).toList(), order)

    sut.shutdown()
  }

  @Test
  fun `a player's job does not wait for a save of the whole server`() {
    val sut = AsyncJobExecutor(workerCount = 1)
    val release = CountDownLatch(1)
    val playerJob = CountDownLatch(1)

    sut.submit(ServerJobKey("a long save")) { release.await() }
    sut.submit(key = 1L) { playerJob.countDown() }

    assertTrue(playerJob.await(2, TimeUnit.SECONDS))

    release.countDown()
    sut.shutdown()
  }

  @Test
  fun `jobs with different keys can run in parallel`() {
    val sut = AsyncJobExecutor(workerCount = 4)
    val concurrent = AtomicInteger(0)
    val maxConcurrent = AtomicInteger(0)
    val release = CountDownLatch(1)
    val started = CountDownLatch(4)

    repeat(4) { i ->
      sut.submit(key = "key-$i") {
        val now = concurrent.incrementAndGet()
        maxConcurrent.updateAndGet { prev -> maxOf(prev, now) }
        started.countDown()
        release.await(2, TimeUnit.SECONDS)
        concurrent.decrementAndGet()
      }
    }

    assertTrue(started.await(2, TimeUnit.SECONDS))
    release.countDown()

    await().atMost(2, TimeUnit.SECONDS).until { concurrent.get() == 0 }
    assertTrue(maxConcurrent.get() > 1)

    sut.shutdown()
  }

  @Test
  fun `a failing job is caught and does not stop later jobs on the same key`() {
    val sut = AsyncJobExecutor(workerCount = 1)
    val ran = CountDownLatch(1)

    sut.submit(key = "k") { throw RuntimeException("boom") }
    sut.submit(key = "k") { ran.countDown() }

    assertTrue(ran.await(2, TimeUnit.SECONDS))

    sut.shutdown()
  }

  @Test
  fun `finished and failed jobs are counted with their wait and run time`() {
    val sut = AsyncJobExecutor(workerCount = 1)

    sut.submit(key = "k") { Thread.sleep(20) }
    sut.submit(key = "k") { throw RuntimeException("boom") }
    sut.awaitPending("k")

    assertEquals(2L, sut.finishedJobs)
    assertEquals(1L, sut.failedJobs)
    assertTrue(sut.jobRunNanos >= TimeUnit.MILLISECONDS.toNanos(20))
    // The second job waited behind the first one's sleep.
    assertTrue(sut.jobWaitNanos >= TimeUnit.MILLISECONDS.toNanos(15))

    sut.shutdown()
  }

  @Test
  fun `pending jobs are reported per worker`() {
    val sut = AsyncJobExecutor(workerCount = 1)
    val release = CountDownLatch(1)

    sut.submit(key = 7L) { release.await() }
    sut.submit(key = 7L) { }
    sut.submit(key = 7L) { }

    await().atMost(2, TimeUnit.SECONDS).until { sut.pendingJobsOf(0) == 2 }

    release.countDown()
    sut.shutdown()
  }

  @Test
  fun `awaitPending returns only after the jobs queued on its key have run`() {
    val sut = AsyncJobExecutor(workerCount = 2)
    val done = AtomicInteger()

    sut.submit(key = 7L) {
      Thread.sleep(200)
      done.incrementAndGet()
    }
    val allRan = sut.awaitPending(7L)

    assertTrue(allRan)
    assertEquals(1, done.get())
    sut.shutdown()
  }

  @Test
  fun `awaitPending says when the jobs on its key did not finish in time`() {
    val sut = AsyncJobExecutor(workerCount = 1)
    val release = CountDownLatch(1)

    sut.submit(key = 7L) { release.await() }

    assertFalse(sut.awaitPending(7L, timeoutSeconds = 0L))
    release.countDown()
    sut.shutdown()
  }

  @Test
  fun `awaitPending on a worker does not wait for itself`() {
    val sut = AsyncJobExecutor(workerCount = 1)
    val latch = CountDownLatch(1)

    sut.submit(key = 7L) {
      sut.awaitPending(7L)
      latch.countDown()
    }

    assertTrue(latch.await(2, TimeUnit.SECONDS), "a worker waiting on its own queue would never finish")
    sut.shutdown()
  }

  @Test
  fun `a submitted job is never lost, however many wait, and never run on the caller`() {
    val sut = AsyncJobExecutor(workerCount = 1, queueCapacity = 1)
    val release = CountDownLatch(1)
    val ranOn = CopyOnWriteArrayList<Thread>()

    sut.submit(key = 1L) { release.await() }
    repeat(5) { sut.submit(key = 1L) { ranOn.add(Thread.currentThread()) } }
    release.countDown()
    sut.awaitPending(1L)

    assertEquals(5, ranOn.size)
    assertEquals(0L, sut.rejectedJobs)
    assertTrue(ranOn.none { it === Thread.currentThread() })

    sut.shutdown()
  }

  @Test
  fun `a job counts for the account whose message queued it, until it has run`() {
    val backlog = AccountBacklog()
    val sut = AsyncJobExecutor(workerCount = 1, backlog = backlog)
    val release = CountDownLatch(1)
    val hadRoom = CountDownLatch(1)

    backlog.attributeTo(ACCOUNT) {
      sut.submit(key = 1L) { release.await() }
      repeat(AccountBacklog.LIMIT - 1) { sut.submit(key = 1L) { error("a failed job is done too") } }
    }
    backlog.whenRoom(ACCOUNT) { hadRoom.countDown() }

    assertEquals(1L, hadRoom.count, "the account has all the jobs it may have")
    release.countDown()
    assertTrue(hadRoom.await(2, TimeUnit.SECONDS))

    sut.shutdown()
  }

  @Test
  fun `a job after the shutdown is counted as lost`() {
    val sut = AsyncJobExecutor(workerCount = 1)
    sut.shutdown()

    sut.submit(key = 1L) { }

    assertEquals(1L, sut.rejectedJobs)
  }

  private companion object {
    const val ACCOUNT = 3L
  }
}
