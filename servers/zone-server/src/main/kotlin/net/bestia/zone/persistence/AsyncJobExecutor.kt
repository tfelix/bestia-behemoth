package net.bestia.zone.persistence

import io.github.oshai.kotlinlogging.KotlinLogging
import jakarta.annotation.PreDestroy
import org.springframework.stereotype.Service
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.LongAdder
import net.bestia.zone.ecs.core.RateLimitedLog
import net.bestia.zone.ecs.core.WorldChanges
import net.bestia.zone.ecs.core.isFatal
import net.bestia.zone.message.AccountBacklog

/**
 * Runs database and other blocking work off the tick thread. Network sends never come here: they leave
 * through the tick's outbox, so a slow query cannot delay anybody's packets.
 *
 * ### Ordering
 * A job submitted with a [submit] `key` is guaranteed to never run concurrently with another job
 * sharing that key, and runs strictly in submission order relative to it (one single-threaded
 * worker per key, picked by hash). This matters whenever a job does a read-modify-write against
 * shared state - e.g. two loots racing to persist the same master's DB inventory row would
 * otherwise be able to interleave into a lost update. Jobs with different keys may run fully in
 * parallel. Always key by a stable domain id (e.g. a masterId or accountId), never by a transient
 * ECS entity id.
 *
 * A [ServerJobKey] has a worker of its own. Its jobs write hundreds of rows at once, and a player whose purchase
 * shared a worker with them would wait for all of those.
 *
 * ### Never dropped
 * [submit] always takes the job: a lost write is a lost item. What a client causes is held back where it comes
 * in, see [AccountBacklog]. Only [trySubmit] refuses once a worker has [queueCapacity] jobs waiting, for a caller
 * that tries again later. Neither runs a job on the caller, which is usually the tick.
 *
 * ### Run again
 * A job that lost a lock race or found no connection runs again, but only while it has neither committed nor
 * changed the world: what it already did would be done twice.
 */
@Service
class AsyncJobExecutor(
  workerCount: Int = 4,
  private val queueCapacity: Int = 2048,
  private val backlog: AccountBacklog = AccountBacklog(),
  private val commits: CommitCounter = CommitCounter(),
) {
  private val playerWorkers = List(workerCount) { i -> worker("zone-db-job-$i") }
  private val serverWorker = worker("zone-db-job-server")
  private val workers = playerWorkers + serverWorker

  private fun worker(name: String): ThreadPoolExecutor {
    return ThreadPoolExecutor(1, 1, 0L, TimeUnit.MILLISECONDS, LinkedBlockingQueue()) { r ->
      Thread({
        ON_WORKER.set(true)
        r.run()
      }, name)
    }
  }

  private val rejected = AtomicLong()
  private val finished = LongAdder()
  private val failed = LongAdder()
  private val retried = LongAdder()
  private val fencedOff = LongAdder()
  private val waitNanos = LongAdder()
  private val runNanos = LongAdder()
  private val rejectionLog = RateLimitedLog()
  private val backlogLog = RateLimitedLog(intervalMillis = 10_000L)

  /** Jobs waiting on all workers right now. */
  val pendingJobs: Int
    get() {
      return workers.sumOf { it.queue.size }
    }

  /** Jobs not taken since start: a [trySubmit] on a full queue, or any job after [shutdown]. */
  val rejectedJobs: Long
    get() {
      return rejected.get()
    }

  /** Jobs run since start, the failed ones included. */
  val finishedJobs: Long
    get() {
      return finished.sum()
    }

  val failedJobs: Long
    get() {
      return failed.sum()
    }

  /** Second and third runs after a lost lock race or a missing connection. */
  val retriedJobs: Long
    get() {
      return retried.sum()
    }

  /** Time the finished jobs spent queued, summed. */
  val jobWaitNanos: Long
    get() {
      return waitNanos.sum()
    }

  /** Time the finished jobs spent running, summed. */
  val jobRunNanos: Long
    get() {
      return runNanos.sum()
    }

  val workerCount: Int
    get() {
      return workers.size
    }

  @Volatile
  private var fence: WriteFence = WriteFence.OPEN

  /** Set once at boot. Not a constructor parameter: the executor exists before anything that can judge. */
  fun guardWith(fence: WriteFence) {
    this.fence = fence
  }

  /** Waits out a pause, so a job never writes while this node cannot prove its id. @return false: do not write */
  private fun mayWrite(): Boolean {
    while (true) {
      when (fence.state()) {
        WriteFence.State.OPEN -> return true
        WriteFence.State.LOST -> return false
        WriteFence.State.PAUSED -> Thread.sleep(FENCE_POLL_MILLIS)
      }
    }
  }

  fun pendingJobsOf(worker: Int): Int {
    return workers[worker].queue.size
  }

  /** Runs [job] on a background worker, keeping jobs sharing [key] strictly ordered. */
  fun submit(key: Any, job: () -> Unit) {
    enqueue(workerFor(key), key, job)
  }

  /**
   * [submit] for work the caller can repeat or take back. False means it was not taken, because its worker is too
   * far behind.
   */
  fun trySubmit(key: Any, job: () -> Unit): Boolean {
    val worker = workerFor(key)

    if (worker.queue.size >= queueCapacity) {
      val total = rejected.incrementAndGet()
      rejectionLog.emit { held -> LOG.warn { "DB job for $key refused, its queue is full ($total refused so far, +$held)" } }
      return false
    }

    return enqueue(worker, key, job)
  }

  private fun enqueue(worker: ThreadPoolExecutor, key: Any, job: () -> Unit): Boolean {
    val queuedAt = System.nanoTime()
    val account = backlog.jobQueued()

    try {
      worker.execute {
        runSafely(key, queuedAt, job)
        account?.let(backlog::jobDone)
      }
    } catch (_: RejectedExecutionException) {
      account?.let(backlog::jobDone)
      rejected.incrementAndGet()
      LOG.error { "DB job for $key is lost, the executor has shut down" }
      return false
    }

    if (worker.queue.size > queueCapacity / 2) {
      backlogLog.emit { _ -> LOG.warn { "DB jobs are backing up: $pendingJobs waiting" } }
    }

    return true
  }

  /**
   * Blocks until every job queued on [key] so far has run, so the caller reads what they wrote. Never waits
   * on a worker thread: two workers waiting on each other would never finish.
   *
   * @return false when some of them may still have to run
   */
  fun awaitPending(key: Any, timeoutSeconds: Long = 10L): Boolean {
    if (ON_WORKER.get() == true) return false

    try {
      workerFor(key).submit {}.get(timeoutSeconds, TimeUnit.SECONDS)
      return true
    } catch (_: TimeoutException) {
      LOG.warn { "Jobs for $key did not finish within $timeoutSeconds s" }
    } catch (_: RejectedExecutionException) {
      LOG.warn { "Could not wait for the jobs of $key, the executor has shut down" }
    }

    return false
  }

  /**
   * Blocks until every job queued so far has run, on every key.
   *
   * @return false when some of them may still have to run
   */
  fun awaitAllPending(timeoutSeconds: Long): Boolean {
    check(ON_WORKER.get() != true) { "A worker waiting for all workers would wait for itself" }

    val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(timeoutSeconds)
    try {
      val markers = workers.map { it.submit {} }
      markers.forEach { it.get(deadline - System.nanoTime(), TimeUnit.NANOSECONDS) }
    } catch (_: TimeoutException) {
      return false
    } catch (_: RejectedExecutionException) {
      return false
    }

    return true
  }

  private fun workerFor(key: Any): ThreadPoolExecutor {
    if (key is ServerJobKey) return serverWorker

    return playerWorkers[(key.hashCode() and Int.MAX_VALUE) % playerWorkers.size]
  }

  private fun runSafely(key: Any, queuedAt: Long, job: () -> Unit) {
    val started = System.nanoTime()
    waitNanos.add(started - queuedAt)

    try {
      runRetrying(key, job)
    } catch (e: InterruptedException) {
      // Shutdown during a pause: the job must not write.
      fencedOff.increment()
      Thread.currentThread().interrupt()
    } catch (e: Throwable) {
      if (e.isFatal()) throw e
      failed.increment()
      LOG.error(e) { "DB job for $key failed: ${e.message}" }
    } finally {
      runNanos.add(System.nanoTime() - started)
      finished.increment()
    }
  }

  private fun runRetrying(key: Any, job: () -> Unit) {
    val untouched = effectsOfThisThread()
    var attempt = 1

    while (true) {
      if (!mayWrite()) {
        fencedOff.increment()
        return
      }

      try {
        job()
        return
      } catch (e: Exception) {
        if (!e.isTransientDbFailure() || attempt >= ATTEMPTS || effectsOfThisThread() != untouched) throw e

        retried.increment()
        LOG.warn { "DB job for $key failed, trying again: ${e.message}" }
        Thread.sleep(RETRY_PAUSE_MILLIS * attempt)
        attempt++
      }
    }
  }

  private fun effectsOfThisThread(): Long {
    return commits.ofThisThread() + WorldChanges.ofThisThread()
  }

  /** Runs what is queued, waiting up to [timeoutSeconds] per worker, then stops; later submits are lost. */
  @PreDestroy
  fun shutdown() {
    shutdown(timeoutSeconds = 5)
  }

  fun shutdown(timeoutSeconds: Long) {
    workers.forEach { it.shutdown() }
    workers.forEach {
      try {
        if (!it.awaitTermination(timeoutSeconds, TimeUnit.SECONDS)) it.shutdownNow()
      } catch (_: InterruptedException) {
        it.shutdownNow()
      }
    }
  }

  companion object {
    private val LOG = KotlinLogging.logger { }
    private const val FENCE_POLL_MILLIS = 100L
    private const val ATTEMPTS = 3
    private const val RETRY_PAUSE_MILLIS = 50L
    private val ON_WORKER = ThreadLocal.withInitial { false }
  }
}
