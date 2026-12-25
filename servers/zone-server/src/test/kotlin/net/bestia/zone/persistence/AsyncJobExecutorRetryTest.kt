package net.bestia.zone.persistence

import net.bestia.zone.ecs.core.testWorld
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Test
import org.springframework.dao.CannotAcquireLockException
import org.springframework.transaction.PlatformTransactionManager
import org.springframework.transaction.TransactionDefinition
import org.springframework.transaction.support.AbstractPlatformTransactionManager
import org.springframework.transaction.support.DefaultTransactionStatus
import org.springframework.transaction.support.TransactionTemplate
import kotlin.test.assertEquals

class AsyncJobExecutorRetryTest {

  private val commits = CommitCounter()
  private val sut = AsyncJobExecutor(workerCount = 1, commits = commits)
  private val transactions = TransactionTemplate(transactionManager())
  private var runs = 0

  @AfterEach
  fun shutDown() {
    sut.shutdown()
  }

  @Test
  fun `a job that lost a lock race runs again before the next job of its key`() {
    val order = mutableListOf<String>()

    sut.submit(KEY) {
      failFirstRuns(1)
      order += "first"
    }
    sut.submit(KEY) { order += "second" }
    sut.awaitPending(KEY)

    assertEquals(listOf("first", "second"), order)
    assertEquals(1, sut.retriedJobs)
    assertEquals(0, sut.failedJobs)
  }

  @Test
  fun `a job that keeps losing gives up after three runs`() {
    sut.submit(KEY) { failFirstRuns(10) }
    sut.awaitPending(KEY)

    assertEquals(3, runs)
    assertEquals(1, sut.failedJobs)
  }

  @Test
  fun `a job with a bug does not run again`() {
    sut.submit(KEY) {
      runs++
      error("a bug")
    }
    sut.awaitPending(KEY)

    assertEquals(1, runs)
  }

  /** The first transaction is in the database, so a second run would pay out twice. */
  @Test
  fun `a job that has committed does not run again`() {
    sut.submit(KEY) {
      transactions.executeWithoutResult { }
      failFirstRuns(1)
    }
    sut.awaitPending(KEY)

    assertEquals(1, runs)
    assertEquals(1, sut.failedJobs)
  }

  @Test
  fun `a job that has only read runs again`() {
    val reading = TransactionTemplate(transactions.transactionManager!!).apply { isReadOnly = true }

    sut.submit(KEY) {
      reading.executeWithoutResult { }
      failFirstRuns(1)
    }
    sut.awaitPending(KEY)

    assertEquals(2, runs)
  }

  @Test
  fun `a job that has changed the world does not run again`() {
    val world = testWorld()

    sut.submit(KEY) {
      world.createEntity { }
      failFirstRuns(1)
    }
    sut.awaitPending(KEY)

    assertEquals(1, runs)
  }

  private fun failFirstRuns(failing: Int) {
    runs++
    if (runs <= failing) throw CannotAcquireLockException("deadlock")
  }

  private fun transactionManager(): PlatformTransactionManager {
    val manager = object : AbstractPlatformTransactionManager() {
      override fun doGetTransaction(): Any {
        return Any()
      }

      override fun doBegin(transaction: Any, definition: TransactionDefinition) = Unit
      override fun doCommit(status: DefaultTransactionStatus) = Unit
      override fun doRollback(status: DefaultTransactionStatus) = Unit
    }
    manager.addListener(commits)

    return manager
  }

  private companion object {
    const val KEY = "k"
  }
}
