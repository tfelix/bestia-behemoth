package net.bestia.zone.gamelog

import io.github.oshai.kotlinlogging.KotlinLogging
import jakarta.annotation.PreDestroy
import net.bestia.zone.config.GameLogConfig
import net.bestia.zone.gamelog.persistence.GameLogStore
import net.bestia.zone.persistence.AsyncJobExecutor
import net.bestia.zone.persistence.afterCommit
import net.bestia.zone.world.WorldService
import net.bestia.zone.world.time.BestiaClock
import net.bestia.zone.persistence.ServerJobKey
import org.springframework.dao.DataAccessException
import org.springframework.scheduling.annotation.Scheduled
import org.springframework.stereotype.Service
import org.springframework.transaction.TransactionException
import org.springframework.transaction.support.TransactionTemplate
import java.time.Clock
import java.time.Instant
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.LongAdder

/** Gathers events in memory and writes them, and what they count for, in one transaction about every second. */
@Service
class GameLogWriter(
  private val config: GameLogConfig,
  private val store: GameLogStore,
  private val whereabouts: Whereabouts,
  private val worldService: WorldService,
  private val gameClock: BestiaClock,
  private val jobs: AsyncJobExecutor,
  private val transactions: TransactionTemplate,
  private val clock: Clock = Clock.systemUTC(),
) : GameLog {

  /** @param written true when its row is in the log already and only the counting is left */
  private class Pending(val stamped: StampedEvent, val written: Boolean)

  private val queue = LinkedBlockingQueue<Pending>(config.queueCapacity)
  private val flushQueued = AtomicBoolean()

  /** Taken off the queue but not written yet, because the database failed. Only the flush touches it. */
  private var unwritten: List<Pending> = emptyList()
  private var failures = 0

  /** Firsts that are taken, so the same one is not tried with every kill. */
  private val taken = ConcurrentHashMap.newKeySet<String>()
  private val crafterIds = ConcurrentHashMap<String, Long>()

  private val written = LongAdder()
  private val dropped = LongAdder()

  val waiting: Int
    get() {
      return queue.size
    }

  val writtenEvents: Long
    get() {
      return written.sum()
    }

  /** Lost since start, because the queue was full or the database refused them again and again. */
  val droppedEvents: Long
    get() {
      return dropped.sum()
    }

  override fun record(event: GameEvent) {
    val stamped = stamp(event) ?: return
    enqueue(Pending(stamped, written = !event.kind.logged))
  }

  override fun recordWithin(events: List<GameEvent>) {
    val stamped = events.mapNotNull(::stamp)
    if (stamped.isEmpty()) return

    store.append(stamped)
    afterCommit {
      written.add(stamped.size.toLong())
      stamped.filter { Derivation.of(it).isNotEmpty() }.forEach { enqueue(Pending(it, written = true)) }
    }
  }

  private fun stamp(event: GameEvent): StampedEvent? {
    if (!worldService.isLoaded) return null

    val at = event.at ?: event.masterId?.let(whereabouts::of)
    val now = Instant.now(clock)
    return StampedEvent(event.copy(at = at), worldService.record.id, now, gameClock.now().absoluteDay.toLong())
  }

  private fun enqueue(pending: Pending) {
    if (!queue.offer(pending)) {
      dropped.increment()
    }
  }

  @Scheduled(fixedDelay = FLUSH_EVERY_MS)
  fun flushSoon() {
    if (queue.isEmpty() && unwritten.isEmpty()) return
    if (!flushQueued.compareAndSet(false, true)) return

    val accepted = jobs.trySubmit(JOB_KEY) {
      flushQueued.set(false)
      flush()
    }
    if (!accepted) flushQueued.set(false)
  }

  /** Writes everything waiting now. */
  @PreDestroy
  @Synchronized
  fun flush() {
    do {
      val batch = unwritten.ifEmpty { ArrayList<Pending>().also { queue.drainTo(it, config.rowsPerFlush) } }
      unwritten = batch
      if (batch.isEmpty()) return
      if (!write(batch)) return
      unwritten = emptyList()
    } while (batch.size >= config.rowsPerFlush)
  }

  /** @return false when the batch has to be tried again */
  private fun write(batch: List<Pending>): Boolean {
    val firsts = HashSet<String>()
    try {
      transactions.executeWithoutResult {
        val rows = batch.filterNot { it.written }.map { it.stamped }
        store.append(rows)
        batch.map { it.stamped }.groupBy { it.worldId }.forEach { (worldId, events) -> count(worldId, events, firsts) }
      }
    } catch (e: DataAccessException) {
      return giveUpOn(batch, e)
    } catch (e: TransactionException) {
      return giveUpOn(batch, e)
    }
    taken.addAll(firsts)
    failures = 0
    written.add(batch.count { !it.written }.toLong())
    return true
  }

  private fun giveUpOn(batch: List<Pending>, e: Exception): Boolean {
    failures += 1
    if (failures < TRIES) {
      LOG.warn(e) { "${batch.size} events of the game log are not written yet; trying again" }
      return false
    }
    LOG.error(e) { "${batch.size} events of the game log are lost after $TRIES tries" }
    failures = 0
    dropped.add(batch.size.toLong())
    return true
  }

  private fun count(worldId: Long, events: List<StampedEvent>, firsts: MutableSet<String>) {
    val counts = HashMap<Triple<Tally, Long, String>, Derived.Count>()

    fun add(count: Derived.Count) {
      counts.merge(Triple(count.tally, count.ownerId, count.subject), count) { a, b ->
        a.copy(amount = if (a.tally.highest) maxOf(a.amount, b.amount) else a.amount + b.amount)
      }
    }

    events.forEach { stamped ->
      Derivation.of(stamped).forEach { derived ->
        when (derived) {
          is Derived.Count -> add(derived)
          is Derived.WorkHeld -> crafterIdOf(derived.crafterName)
            ?.takeIf { it != derived.holderId }
            ?.let { add(Derived.Count(Tally.WORKS_HELD_BY, it, derived.holderId.toString(), 1)) }
          is Derived.First -> {
            val key = "$worldId/${derived.highlight}/${derived.subject}/${if (derived.shared) derived.ownerId else 0}"
            if (key !in taken && firsts.add(key)) store.addFirst(worldId, stamped.day, derived)
          }
          is Derived.Ended -> store.end(worldId, stamped.day, derived)
        }
      }
    }
    store.addTallies(worldId, counts.values)
  }

  private fun crafterIdOf(name: String): Long? {
    return crafterIds[name] ?: store.masterIdOf(name)?.also { crafterIds[name] = it }
  }

  private companion object {
    private val LOG = KotlinLogging.logger { }

    val JOB_KEY = ServerJobKey("game-log")
    const val FLUSH_EVERY_MS = 1_000L
    const val TRIES = 5
  }
}
