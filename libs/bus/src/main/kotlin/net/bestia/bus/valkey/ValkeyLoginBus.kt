package net.bestia.bus.valkey

import io.github.oshai.kotlinlogging.KotlinLogging
import io.lettuce.core.RedisClient
import io.lettuce.core.RedisException
import io.lettuce.core.pubsub.RedisPubSubAdapter
import io.lettuce.core.pubsub.StatefulRedisPubSubConnection
import net.bestia.bus.BusJson
import net.bestia.bus.BusKeys
import net.bestia.bus.LoginBus
import net.bestia.bus.LoginUnavailableException
import net.bestia.bus.contract.LoginCommand
import net.bestia.bus.contract.LoginReply
import net.bestia.bus.contract.LoginRequest
import java.time.Duration
import java.util.UUID
import java.util.concurrent.CompletableFuture
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

/**
 * Request/reply with the login server over pub/sub. A lost message costs a timeout, never a wrong answer. The
 * connections open on first use, so a server can start while Valkey is down.
 */
class ValkeyLoginBus(client: RedisClient, instanceId: String) : LoginBus, AutoCloseable {

  private val replyChannel = BusKeys.loginReplies(instanceId)
  private val pending = ConcurrentHashMap<String, CompletableFuture<LoginReply.Outcome>>()

  private val publisher = LateConnection { client.connect() }
  private val subscriber = LateConnection { subscribeToReplies(client) }

  override fun send(
    actorAccountId: Long,
    command: LoginCommand,
    timeout: Duration,
  ): CompletableFuture<LoginReply.Outcome> {
    val commands = try {
      subscriber.get()
      publisher.get().async()
    } catch (e: RedisException) {
      return CompletableFuture.failedFuture(e)
    }
    val request = LoginRequest(
      correlationId = UUID.randomUUID().toString(),
      replyTo = replyChannel,
      deadlineEpochMs = System.currentTimeMillis() + timeout.toMillis(),
      actorAccountId = actorAccountId,
      command = command,
    )

    val outcome = CompletableFuture<LoginReply.Outcome>()
    pending[request.correlationId] = outcome
    outcome.whenComplete { _, _ -> pending.remove(request.correlationId) }
    outcome.orTimeout(timeout.toMillis(), TimeUnit.MILLISECONDS)

    val json = BusJson.mapper.writeValueAsString(request)
    commands.publish(BusKeys.LOGIN_COMMANDS, json).whenComplete { receivers, error ->
      when {
        error != null -> outcome.completeExceptionally(error)
        receivers == 0L -> outcome.completeExceptionally(LoginUnavailableException())
      }
    }

    return outcome
  }

  private fun subscribeToReplies(client: RedisClient): StatefulRedisPubSubConnection<String, String> {
    val connection = client.connectPubSub()
    connection.addListener(object : RedisPubSubAdapter<String, String>() {
      override fun message(channel: String, message: String) {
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

  private fun onReply(message: String) {
    val reply = try {
      BusJson.mapper.readValue(message, LoginReply::class.java)
    } catch (e: Exception) {
      LOG.warn(e) { "Dropped an unreadable reply on $replyChannel" }
      return
    }

    // Absent when the caller gave up already.
    pending[reply.correlationId]?.complete(reply.outcome)
  }

  override fun close() {
    subscriber.close()
    publisher.close()
  }

  private companion object {
    val LOG = KotlinLogging.logger { }
  }
}
