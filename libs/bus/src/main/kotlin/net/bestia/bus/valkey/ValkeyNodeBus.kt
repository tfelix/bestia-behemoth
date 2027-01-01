package net.bestia.bus.valkey

import net.bestia.bus.NodeChoice
import io.github.oshai.kotlinlogging.KotlinLogging
import io.lettuce.core.RedisClient
import io.lettuce.core.RedisException
import io.lettuce.core.codec.ByteArrayCodec
import io.lettuce.core.codec.RedisCodec
import io.lettuce.core.codec.StringCodec
import io.lettuce.core.pubsub.RedisPubSubAdapter
import io.lettuce.core.pubsub.StatefulRedisPubSubConnection
import net.bestia.bus.BusFrame
import net.bestia.bus.BusKeys
import net.bestia.bus.Directory
import net.bestia.bus.NodeBus
import net.bestia.bus.ZoneUnavailableException
import net.bestia.bus.contract.BusReply
import net.bestia.bus.contract.BusRequest
import net.bestia.bus.contract.ZoneQuery
import java.time.Duration
import java.util.UUID
import java.util.concurrent.CompletableFuture
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException
import java.util.concurrent.atomic.LongAdder

/**
 * Request/reply over pub/sub. A lost message costs a timeout, never a wrong answer: replies are matched by
 * correlation id, and one that arrives after its caller gave up finds nothing waiting and is dropped.
 * The connections open on first use, so a server can start while Valkey is down.
 *
 * @param defaultNode where a request goes for an account the [directory] has no entry for, i.e. one that is not
 *   in the world, while there is no [choice]
 * @param choice picks a node that is up instead, and a second one when the first does not listen
 */
class ValkeyNodeBus(
  client: RedisClient,
  private val directory: Directory,
  private val defaultNode: String,
  instanceId: String,
  private val choice: NodeChoice? = null,
) : NodeBus, AutoCloseable {

  private val codec: RedisCodec<String, ByteArray> = RedisCodec.of(StringCodec.UTF8, ByteArrayCodec.INSTANCE)
  private val replyChannel = BusKeys.replies(instanceId)
  private val pending = ConcurrentHashMap<String, CompletableFuture<BusReply>>()

  private val asks = LongAdder()
  private val timeouts = LongAdder()
  private val unavailable = LongAdder()
  private val publishErrors = LongAdder()
  private val unreadableReplies = LongAdder()
  private val orphanReplies = LongAdder()

  /** Requests sent since start; what [timeoutCount] and the rest are a share of. For a metrics binder to read. */
  val askCount: Long get() = asks.sum()

  /** Requests whose caller gave up before a reply came. */
  val timeoutCount: Long get() = timeouts.sum()

  /** Requests no zone was listening for. */
  val unavailableCount: Long get() = unavailable.sum()

  /** Requests that never got out: Valkey did not say which node to ask, or did not take the publish. */
  val publishErrorCount: Long get() = publishErrors.sum()

  /** Replies that arrived on this instance's channel and could not be decoded. */
  val unreadableReplyCount: Long get() = unreadableReplies.sum()

  /** Replies nobody was waiting for any more: the caller timed out first, or the reply was not meant for it. */
  val orphanReplyCount: Long get() = orphanReplies.sum()

  /** Requests sent and not yet answered. */
  val pendingCount: Int get() = pending.size

  private val publisher = LateConnection { client.connect(codec) }
  private val subscriber = LateConnection { subscribeToReplies(client) }

  override fun ask(
    accountId: Long,
    query: ZoneQuery,
    idempotencyKey: String?,
    timeout: Duration,
  ): CompletableFuture<BusReply> {
    val node = try {
      subscriber.get()
      publisher.get()
      directory.nodeOf(accountId) ?: choice?.nodeFor(accountId) ?: defaultNode
    } catch (e: RedisException) {
      publishErrors.increment()
      return CompletableFuture.failedFuture(e)
    }
    val request = BusRequest(
      correlationId = UUID.randomUUID().toString(),
      replyTo = replyChannel,
      deadlineEpochMs = System.currentTimeMillis() + timeout.toMillis(),
      accountId = accountId,
      idempotencyKey = idempotencyKey,
      query = query,
    )

    val reply = CompletableFuture<BusReply>()
    pending[request.correlationId] = reply
    asks.increment()
    reply.whenComplete { _, error ->
      pending.remove(request.correlationId)
      if (error is TimeoutException) {
        timeouts.increment()
      }
    }
    reply.orTimeout(timeout.toMillis(), TimeUnit.MILLISECONDS)

    publish(node, BusFrame.encode(request), reply, mayTryAnother = true)

    return reply
  }

  private fun publish(node: String, frame: ByteArray, reply: CompletableFuture<BusReply>, mayTryAnother: Boolean) {
    publisher.get().async().publish(BusKeys.requests(node), frame).whenComplete { receivers, error ->
      when {
        error != null -> {
          publishErrors.increment()
          reply.completeExceptionally(error)
        }

        receivers == 0L -> {
          // Nobody heard it, so asking another node cannot make a write happen twice.
          val other = if (mayTryAnother) choice?.another(node) else null
          if (other != null) {
            publish(other, frame, reply, mayTryAnother = false)
          } else {
            unavailable.increment()
            reply.completeExceptionally(ZoneUnavailableException(node))
          }
        }
      }
    }
  }

  private fun subscribeToReplies(client: RedisClient): StatefulRedisPubSubConnection<String, ByteArray> {
    val connection = client.connectPubSub(codec)
    connection.addListener(object : RedisPubSubAdapter<String, ByteArray>() {
      override fun message(channel: String, message: ByteArray) {
        onReply(message)
      }
    })
    try {
      connection.sync().subscribe(replyChannel)
    } catch (e: RedisException) {
      connection.close()
      throw e
    }

    return connection
  }

  private fun onReply(message: ByteArray) {
    val reply = try {
      BusFrame.decodeReply(message)
    } catch (e: Exception) {
      unreadableReplies.increment()
      LOG.warn(e) { "Dropped an unreadable reply on $replyChannel" }
      return
    }

    val waiting = pending[reply.correlationId]
    if (waiting == null) {
      orphanReplies.increment()
      return
    }
    waiting.complete(reply)
  }

  override fun close() {
    subscriber.close()
    publisher.close()
  }

  private companion object {
    val LOG = KotlinLogging.logger { }
  }
}
