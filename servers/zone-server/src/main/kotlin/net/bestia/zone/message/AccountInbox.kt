package net.bestia.zone.message

import io.github.oshai.kotlinlogging.KotlinLogging
import io.github.oshai.kotlinlogging.withLoggingContext
import jakarta.annotation.PreDestroy
import net.bestia.zone.ecs.core.World
import net.bestia.zone.ecs.core.WorldView
import net.bestia.zone.util.AccountId
import org.springframework.beans.factory.ObjectProvider
import org.springframework.stereotype.Component
import java.util.ArrayDeque
import java.util.UUID
import java.util.concurrent.CompletableFuture
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong

/**
 * Runs each account's messages one at a time and in the order they arrived, on the tick thread or on an IO
 * thread. A Netty thread only decodes and hands over, so neither the tick nor a slow handler holds up the
 * other connections on its event loop.
 *
 * A full inbox, or a handler that fails for good, ends the connection: dropping a message silently would leave the
 * client and the server disagreeing about a trade or an equipped item. Only a session change is never refused.
 */
@Component
class AccountInbox(
  private val world: WorldView,
  private val outbox: TickOutbox,
  private val connections: ObjectProvider<ConnectionTerminator>,
  private val metrics: MessageMetrics = MessageMetrics(),
  private val backlog: AccountBacklog = AccountBacklog(),
  private val attempts: MessageAttempts = MessageAttempts { _, work -> work() },
) : AccountTaskExecutor {

  private sealed class Item(val lane: MessageMetrics.Lane) {
    val done = CompletableFuture<Unit>()

    val enqueuedAt = System.nanoTime()

    class OnTick(val task: World.() -> Unit) : Item(MessageMetrics.Lane.TICK)

    class OnIo(val pool: ThreadPoolExecutor, lane: MessageMetrics.Lane, val task: () -> Unit) : Item(lane)
  }

  private class Mailbox {
    val items = ArrayDeque<Item>()
    var running = false
  }

  private val mailboxes = ConcurrentHashMap<AccountId, Mailbox>()
  private val waiting = AtomicInteger()

  /** Everything that arrived and has not started, which is a mailbox, the world's post queue or the IO lane. */
  private val unstarted = ConcurrentHashMap.newKeySet<Item>()
  private val overflows = AtomicLong()

  private val ioLane = lane("zone-io-lane", IO_THREADS)
  private val slowIoLane = lane("zone-slow-io-lane", SLOW_IO_THREADS)

  /** Messages of all accounts that have arrived and not yet started. */
  val pendingMessages: Int
    get() {
      return waiting.get()
    }

  /** Connections closed since start because their inbox was full. */
  val overflowCount: Long
    get() {
      return overflows.get()
    }

  /**
   * How long the oldest message that has not started has been waiting, 0 when none is. A wait timer only learns
   * of a message once it starts, so this is the one that shows a lane that has stopped.
   */
  val oldestWaitingNanos: Long
    get() {
      val oldest = unstarted.minOfOrNull { it.enqueuedAt } ?: return 0L

      return System.nanoTime() - oldest
    }

  /** IO-lane messages whose account is next, waiting for a free IO thread. */
  val ioQueued: Int
    get() {
      return ioLane.queue.size
    }

  /** As [ioQueued], for the slow IO lane. */
  val slowIoQueued: Int
    get() {
      return slowIoLane.queue.size
    }

  override fun onTick(accountId: AccountId, task: World.() -> Unit): CompletableFuture<Unit> {
    return enqueue(accountId, Item.OnTick(task))
  }

  override fun onIo(accountId: AccountId, task: () -> Unit): CompletableFuture<Unit> {
    return enqueue(accountId, Item.OnIo(ioLane, MessageMetrics.Lane.IO, task))
  }

  override fun onSlowIo(accountId: AccountId, task: () -> Unit): CompletableFuture<Unit> {
    return enqueue(accountId, Item.OnIo(slowIoLane, MessageMetrics.Lane.SLOW_IO, task))
  }

  override fun onSessionChange(accountId: AccountId, task: () -> Unit): CompletableFuture<Unit> {
    return enqueue(accountId, Item.OnIo(slowIoLane, MessageMetrics.Lane.SLOW_IO, task), isRefusable = false)
  }

  private fun lane(name: String, threads: Int): ThreadPoolExecutor {
    val started = AtomicInteger()

    return ThreadPoolExecutor(threads, threads, 0L, TimeUnit.MILLISECONDS, LinkedBlockingQueue()) { r ->
      Thread(r, "$name-${started.getAndIncrement()}").apply { isDaemon = true }
    }
  }

  private fun enqueue(accountId: AccountId, item: Item, isRefusable: Boolean = true): CompletableFuture<Unit> {
    var overflow = false
    var start = false

    mailboxes.compute(accountId) { _, existing ->
      val box = existing ?: Mailbox()
      if (isRefusable && box.items.size >= CAPACITY) {
        overflow = true
      } else {
        waiting.incrementAndGet()
        unstarted.add(item)
        box.items.addLast(item)
        start = !box.running
        box.running = true
      }
      box
    }

    if (overflow) {
      overflows.incrementAndGet()
      LOG.warn { "Inbox of account $accountId is full; closing the connection" }
      terminate(accountId, "INBOX_OVERFLOW")
      item.done.completeExceptionally(IllegalStateException("Inbox of account $accountId is full"))
    } else if (start) {
      runNext(accountId)
    }

    return item.done
  }

  private fun runNext(accountId: AccountId) {
    backlog.whenRoom(accountId) { startNext(accountId) }
  }

  private fun startNext(accountId: AccountId) {
    var next: Item? = null

    // Atomic with enqueue: an account with nothing left gives its mailbox up, and a new message makes a new one.
    mailboxes.computeIfPresent(accountId) { _, box ->
      next = box.items.pollFirst()
      if (next == null) null else box.also { waiting.decrementAndGet() }
    }

    when (val item = next ?: return) {
      is Item.OnTick -> world.post {
        runItem(accountId, item) { item.task(this) }
        runNext(accountId)
      }

      is Item.OnIo -> item.pool.execute {
        runItem(accountId, item) { attempts.run(accountId, item.task) }
        runNext(accountId)
      }
    }
  }

  private fun runItem(accountId: AccountId, item: Item, task: () -> Unit) {
    unstarted.remove(item)
    metrics.waited(item.lane, System.nanoTime() - item.enqueuedAt)

    try {
      withLoggingContext("account" to accountId.toString()) { backlog.attributeTo(accountId, task) }
      // Done once the replies have left too, so whoever waits for the message sees what it sent.
      outbox.afterFlush { item.done.complete(Unit) }
    } catch (e: Throwable) {
      metrics.inboxFailed(item.lane)
      val errorCode = (e as? MessageHandlingFailedException)?.errorCode ?: UUID.randomUUID().toString()
      if (e !is MessageHandlingFailedException) {
        LOG.error(e) { "Work for account $accountId failed [errorCode=$errorCode]" }
      }
      terminate(accountId, "INTERNAL_SERVER_ERROR:$errorCode")
      item.done.completeExceptionally(e)
    }
  }

  private fun terminate(accountId: AccountId, reason: String) {
    val terminator = connections.ifAvailable
    if (terminator == null) {
      LOG.warn { "Would close account $accountId ($reason), but there is no socket" }
      return
    }

    terminator.disconnect(accountId, reason)
  }

  @PreDestroy
  fun shutdown() {
    val lanes = listOf(ioLane, slowIoLane)
    lanes.forEach { it.shutdown() }
    lanes.forEach { it.awaitTermination(5, TimeUnit.SECONDS) }
  }

  companion object {
    private val LOG = KotlinLogging.logger { }

    /** Messages one account may have waiting; a client that gets this far ahead is broken or hostile. */
    const val CAPACITY = 256

    /** They mostly wait, for the database or for the world, so there are more of them than cores to run them. */
    private const val IO_THREADS = 16
    private const val SLOW_IO_THREADS = 4
  }
}
