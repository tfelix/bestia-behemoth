package net.bestia.zone.persistence

import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Test
import org.springframework.dao.CannotAcquireLockException
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import kotlin.test.assertEquals

class MergedWritesTest {

  private val jobs = AsyncJobExecutor(workerCount = 1)
  private val sut = MergedWrites<String, Int>(jobs) { waiting, later -> waiting + later }
  private val written = CopyOnWriteArrayList<Int>()

  @AfterEach
  fun shutDown() {
    jobs.shutdown()
  }

  @Test
  fun `what comes in while a write waits is written with it`() {
    val release = CountDownLatch(1)
    jobs.submit(OWNER) { release.await() }

    repeat(5) { sut.enqueue(OWNER, "arrow", 1) { written += it } }
    sut.enqueue(OWNER, "bolt", 1) { written += it }
    release.countDown()
    jobs.awaitPending(OWNER)

    assertEquals(listOf(5, 1), written)
  }

  @Test
  fun `a write that was already done takes nothing more in`() {
    sut.enqueue(OWNER, "arrow", 1) { written += it }
    jobs.awaitPending(OWNER)
    sut.enqueue(OWNER, "arrow", 1) { written += it }
    jobs.awaitPending(OWNER)

    assertEquals(listOf(1, 1), written)
  }

  @Test
  fun `a write that lost a lock race keeps its value for the next try`() {
    var tries = 0

    sut.enqueue(OWNER, "arrow", 3) {
      if (tries++ == 0) throw CannotAcquireLockException("deadlock")
      written += it
    }
    jobs.awaitPending(OWNER)

    assertEquals(listOf(3), written)
  }

  private companion object {
    const val OWNER = 1L
  }
}
