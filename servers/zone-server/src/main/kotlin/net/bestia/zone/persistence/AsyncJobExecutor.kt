package net.bestia.zone.persistence

import io.github.oshai.kotlinlogging.KotlinLogging
import jakarta.annotation.PreDestroy
import org.springframework.stereotype.Service
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.LongAdder
import net.bestia.zone.ecs.core.RateLimitedLog
import net.bestia.zone.ecs.core.isFatal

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
 * ### Bounded
 * Each worker queues at most [queueCapacity] jobs. A job that does not fit is dropped and counted rather
 * than run on the caller, because the caller is usually the tick, and the tick must never wait on the DB.
 */
@Service
class AsyncJobExecutor(
  workerCount: Int = 4,
  private val queueCapacity: Int = 2048,
) {
  private val workers: List<ThreadPoolExecutor> = List(workerCount) { i ->
    ThreadPoolExecutor(1, 1, 0L, TimeUnit.MILLISECONDS, ArrayBlockingQueue(queueCapacity)) { r ->
      Thread({
        ON_WORKER.set(true)
        r.run()
      }, "zone-db-job-$i")
    }
  }

  private val rejected = AtomicLong()
  private val finished = LongAdder()
  private val failed = LongAdder()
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

  /** Jobs dropped since start because their worker's queue was full. */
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
    trySubmit(key, job)
  }

  /**
   * [submit], saying whether the job was taken. False means it was dropped because its worker's queue was full,
   * which a caller that records the work as done must take back.
   */
  fun trySubmit(key: Any, job: () -> Unit): Boolean {
    val worker = workerFor(key.hashCode())
    val queuedAt = System.nanoTime()

    try {
      worker.execute { runSafely(key, queuedAt, job) }
    } catch (_: RejectedExecutionException) {
      val total = rejected.incrementAndGet()
      rejectionLog.emit { held -> LOG.error { "DB job for $key dropped, its queue is full ($total dropped so far, +$held)" } }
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
   */
  fun awaitPending(key: Any, timeoutSeconds: Long = 10L) {
    if (ON_WORKER.get() == true) return

    try {
      workerFor(key.hashCode()).submit {}.get(timeoutSeconds, TimeUnit.SECONDS)
    } catch (_: TimeoutException) {
      LOG.warn { "Jobs for $key did not finish within $timeoutSeconds s; going on without them" }
    } catch (_: RejectedExecutionException) {
      LOG.warn { "Could not wait for the jobs of $key, the queue is full; going on without them" }
    }
  }

  /**
   * Blocks until every job queued so far has run, on every key. Unlike [awaitPending] it says when it could
   * not wait, for a caller that must not go on then.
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

  private fun workerFor(hash: Int): ThreadPoolExecutor {
    return workers[(hash and Int.MAX_VALUE) % workers.size]
  }

  private fun runSafely(key: Any, queuedAt: Long, job: () -> Unit) {
    val started = System.nanoTime()
    waitNanos.add(started - queuedAt)

    try {
      if (mayWrite()) job() else fencedOff.increment()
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

  /** Runs what is queued, waiting up to [timeoutSeconds] per worker, then stops; later submits are dropped. */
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
    private val ON_WORKER = ThreadLocal.withInitial { false }
  }
}
