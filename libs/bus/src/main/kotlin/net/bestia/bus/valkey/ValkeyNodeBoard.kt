package net.bestia.bus.valkey

import io.lettuce.core.LettuceFutures
import io.lettuce.core.RedisClient
import io.lettuce.core.SetArgs
import net.bestia.bus.BusKeys
import net.bestia.bus.NodeBoard
import net.bestia.bus.NodeNotice
import java.time.Duration

/** The connection opens on first use, so the login server can start while Valkey is down. */
class ValkeyNodeBoard(client: RedisClient) : NodeBoard, AutoCloseable {

  private val opened = LateConnection { client.connect() }
  private val connection get() = opened.get()

  override fun post(notice: NodeNotice, ttlSeconds: Long) {
    val commands = connection.sync()

    commands.sadd(BusKeys.NODES, notice.nodeId)
    commands.set(BusKeys.nodeNotice(notice.nodeId), encode(notice), SetArgs.Builder.ex(ttlSeconds))
  }

  override fun rememberHome(accountIds: Collection<Long>, nodeId: String, ttlSeconds: Long) {
    if (accountIds.isEmpty()) {
      return
    }

    val async = connection.async()
    val writes = accountIds.map { async.set(BusKeys.home(it), nodeId, SetArgs.Builder.ex(ttlSeconds)) }
    LettuceFutures.awaitAll(WRITE_TIMEOUT, *writes.toTypedArray())
  }

  override fun notices(): List<NodeNotice> {
    val commands = connection.sync()
    val nodeIds = commands.smembers(BusKeys.NODES).toList()
    if (nodeIds.isEmpty()) {
      return emptyList()
    }

    val posted = commands.mget(*nodeIds.map { BusKeys.nodeNotice(it) }.toTypedArray())

    return nodeIds.zip(posted).mapNotNull { (nodeId, value) -> if (value.hasValue()) decode(nodeId, value.value) else null }
  }

  override fun homeOf(accountId: Long): String? {
    return connection.sync().get(BusKeys.home(accountId))
  }

  override fun close() {
    opened.close()
  }

  private fun encode(notice: NodeNotice): String {
    return "${notice.players} ${notice.simulatesWorld} ${notice.publicEndpoint}"
  }

  /** A value this build cannot read is treated as no notice: the board is a hint. */
  private fun decode(nodeId: String, value: String): NodeNotice? {
    val parts = value.split(' ', limit = 3)
    val players = parts.getOrNull(0)?.toIntOrNull()
    if (players == null || parts.size < 3) {
      return null
    }

    return NodeNotice(nodeId, publicEndpoint = parts[2], simulatesWorld = parts[1].toBoolean(), players = players)
  }

  private companion object {
    val WRITE_TIMEOUT: Duration = Duration.ofSeconds(5)
  }
}
