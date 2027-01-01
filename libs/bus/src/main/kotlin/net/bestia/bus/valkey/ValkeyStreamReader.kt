package net.bestia.bus.valkey

import io.github.oshai.kotlinlogging.KotlinLogging
import io.lettuce.core.Consumer
import io.lettuce.core.Limit
import io.lettuce.core.Range
import io.lettuce.core.RedisBusyException
import io.lettuce.core.RedisClient
import io.lettuce.core.RedisCommandExecutionException
import io.lettuce.core.RedisException
import io.lettuce.core.StreamMessage
import io.lettuce.core.XGroupCreateArgs
import io.lettuce.core.XReadArgs
import io.lettuce.core.api.StatefulRedisConnection
import net.bestia.bus.BusJson
import net.bestia.bus.StreamEntry
import java.time.Duration
import java.util.concurrent.atomic.LongAdder

/**
 * Reads one stream written by a [ValkeyStreamAppender], three ways: [tail] follows it live, [since] replays what
 * a reader missed, and [consume] works through it as a consumer group, so that an entry is handled once however
 * many instances share the group.
 *
 * Each loop holds a connection of its own, because a blocking read would otherwise stall every other command
 * sharing it. Until Valkey is there the loops keep trying, so a server can start without it.
 */
class ValkeyStreamReader<T : Any>(
  private val client: RedisClient,
  private val stream: String,
  private val type: Class<T>,
) : AutoCloseable {

  private val queries = LateConnection { client.connect() }
  private val loops = mutableListOf<Thread>()

  @Volatile
  private var running = true

  private val delivered = LongAdder()
  private val listenerFailures = LongAdder()
  private val decodeFailures = LongAdder()
  private val readFailures = LongAdder()

  /** Entries handed to a listener without it failing. For a metrics binder to read. */
  val deliveredCount: Long get() = delivered.sum()

  /** Entries whose listener threw. They are logged and skipped. */
  val listenerFailureCount: Long get() = listenerFailures.sum()

  /** Entries that could not be decoded, and were skipped. */
  val decodeFailureCount: Long get() = decodeFailures.sum()

  /** Reads that failed and were retried after a pause. */
  val readFailureCount: Long get() = readFailures.sum()

  /** Calls [listener] for every entry appended from now on. */
  fun tail(name: String, listener: (StreamEntry<T>) -> Unit) {
    tail(name, unlessAway { newestId() } ?: "${System.currentTimeMillis()}-0", listener)
  }

  /**
   * Calls [listener] for every entry after [afterId], and then for every entry appended. A stream id is a time in
   * milliseconds, so `"<epoch ms>-0"` replays everything since that time.
   */
  fun tail(name: String, afterId: String, listener: (StreamEntry<T>) -> Unit) {
    start(name) { connection ->
      // From an id rather than `$`: `$` is re-read on every call, so entries appended between two reads that
      // returned nothing would be skipped.
      var offset = XReadArgs.StreamOffset.from(stream, afterId)

      while (running) {
        val batch = readOrNull { connection.sync().xread(BLOCKING_READ, offset) } ?: continue
        for (message in batch) {
          deliver(message, listener)
          offset = XReadArgs.StreamOffset.from(stream, message.id)
        }
      }
    }
  }

  /** The newest [limit] entries for [accountId] after [lastId], oldest first, as far back as the stream reaches. */
  fun since(lastId: String, accountId: Long, limit: Int = 500): List<StreamEntry<T>> {
    val missed = ArrayDeque<StreamMessage<String, String>>()
    var last = lastId

    while (true) {
      val rest = Range.from(Range.Boundary.excluding(last), Range.Boundary.unbounded<String>())
      val page = queries.get().sync().xrange(stream, rest, Limit.from(PAGE_SIZE))
      page.filterTo(missed) { it.body[ValkeyStreamAppender.ACCOUNT_FIELD] == accountId.toString() }
      while (missed.size > limit) missed.removeFirst()

      if (page.size < PAGE_SIZE) {
        return missed.mapNotNull { decode(it) }
      }
      last = page.last().id
    }
  }

  /** Whether the stream may have dropped entries after [id] already, so that [since] cannot name all that was missed. */
  fun hasDroppedAfter(id: String): Boolean {
    val oldest = queries.get().sync().xrange(stream, Range.unbounded(), Limit.from(1)).firstOrNull()?.id

    return if (oldest == null) id != LOWEST_ID else compareIds(oldest, id) > 0
  }

  /** An id is `<epoch ms>-<sequence>`, and both parts are numbers of varying length. */
  private fun compareIds(a: String, b: String): Int {
    return compareValuesBy(a, b, { it.substringBefore('-').toLong() }, { it.substringAfter('-', "0").toLong() })
  }

  /**
   * Works through the stream as [consumer] of [group]. An entry is acknowledged after [handler] had it, so one that
   * was in hand when the instance stopped is read again after a restart. One [handler] threw on is logged and skipped.
   *
   * A group that does not exist yet starts at the stream's end: it is handed what is appended from now on, not
   * the history before it.
   */
  fun consume(group: String, consumer: String, handler: (StreamEntry<T>) -> Unit) {
    // Without an answer the first read finds no group and creates it.
    unlessAway { createGroup(group) }

    start("$group-$consumer") { connection ->
      val self = Consumer.from(group, consumer)
      // First what this consumer was given and never acknowledged, then new entries.
      var offset = XReadArgs.StreamOffset.from(stream, "0")

      while (running) {
        val batch = readOrNull { readAs(self, connection, offset) } ?: continue
        if (batch.isEmpty() && offset.offset == "0") {
          offset = XReadArgs.StreamOffset.lastConsumed(stream)
        }

        var isAcknowledging = true
        for (message in batch) {
          deliver(message, handler)
          // A lost connection must not end this loop, nor cost a timeout for each entry of the batch.
          isAcknowledging =
            isAcknowledging && readOrNull { connection.sync().xack(stream, group, message.id) } != null
        }
      }
    }
  }

  /** A Valkey that came back without its data has no group either, and no read would ever succeed again. */
  private fun readAs(
    consumer: Consumer<String>,
    connection: StatefulRedisConnection<String, String>,
    offset: XReadArgs.StreamOffset<String>,
  ): List<StreamMessage<String, String>> {
    try {
      return connection.sync().xreadgroup(consumer, BLOCKING_READ, offset)
    } catch (e: RedisCommandExecutionException) {
      if (e.message.orEmpty().startsWith(NO_GROUP)) createGroup(consumer.group)
      throw e
    }
  }

  /** The id of the newest entry, or the lowest id there is when the stream is empty or missing. */
  fun newestId(): String {
    return queries.get().sync().xrevrange(stream, Range.unbounded(), Limit.from(1)).firstOrNull()?.id ?: LOWEST_ID
  }

  private fun createGroup(group: String) {
    try {
      queries.get().sync().xgroupCreate(
        XReadArgs.StreamOffset.latest(stream),
        group,
        XGroupCreateArgs.Builder.mkstream(),
      )
    } catch (_: RedisBusyException) {
      // The group exists already, which is the normal case after the first start.
    }
  }

  private fun deliver(message: StreamMessage<String, String>, listener: (StreamEntry<T>) -> Unit) {
    val entry = decode(message) ?: return
    try {
      listener(entry)
      delivered.increment()
    } catch (e: Throwable) {
      // An Error too: it would end this thread, and nobody would read the stream any more.
      listenerFailures.increment()
      LOG.error(e) { "Handling $stream entry ${message.id} failed" }
    }
  }

  private fun decode(message: StreamMessage<String, String>): StreamEntry<T>? {
    val json = message.body[ValkeyStreamAppender.PAYLOAD_FIELD] ?: return null
    return try {
      StreamEntry(message.id, BusJson.mapper.readValue(json, type))
    } catch (e: Exception) {
      decodeFailures.increment()
      LOG.warn(e) { "Skipped unreadable $stream entry ${message.id}" }
      null
    }
  }

  /** Null while Valkey is away. An answer that refuses the command is still an error. */
  private fun <R> unlessAway(ask: () -> R): R? {
    return try {
      ask()
    } catch (e: RedisCommandExecutionException) {
      throw e
    } catch (e: RedisException) {
      LOG.warn { "Valkey is away (${e.message}); reading $stream once it is back" }
      null
    }
  }

  private fun <R> readOrNull(read: () -> R): R? {
    return try {
      read()
    } catch (e: Exception) {
      if (running) {
        readFailures.increment()
        LOG.warn { "Reading $stream failed (${e.message}); retrying" }
        Thread.sleep(RETRY_PAUSE_MILLIS)
      }
      null
    }
  }

  /** Runs [loop] on a thread and a connection of its own, once Valkey takes one. */
  private fun start(name: String, loop: (StatefulRedisConnection<String, String>) -> Unit) {
    loops += Thread.ofPlatform().name("bus-$stream-$name").daemon().start {
      while (running) {
        val connection = readOrNull { client.connect() } ?: continue
        connection.timeout = READ_TIMEOUT
        connection.use(loop)
      }
    }
  }

  override fun close() {
    running = false
    loops.forEach { it.join(BLOCK_MILLIS * 2) }
    queries.close()
  }

  private companion object {
    const val BLOCK_MILLIS = 2_000L
    const val RETRY_PAUSE_MILLIS = 1_000L
    const val PAGE_SIZE = 500L
    const val NO_GROUP = "NOGROUP"
    const val LOWEST_ID = "0-0"

    /** The client's own timeout may be as short as a blocking read is long. */
    val READ_TIMEOUT: Duration = Duration.ofMillis(BLOCK_MILLIS * 5)
    val BLOCKING_READ: XReadArgs = XReadArgs.Builder.block(BLOCK_MILLIS).count(100)
    val LOG = KotlinLogging.logger { }
  }
}
