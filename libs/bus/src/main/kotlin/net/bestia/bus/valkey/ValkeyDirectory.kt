package net.bestia.bus.valkey

import io.lettuce.core.LettuceFutures
import io.lettuce.core.RedisClient
import io.lettuce.core.SetArgs
import net.bestia.bus.BusKeys
import net.bestia.bus.Directory
import java.time.Duration

/** The connection opens on first use, so a server can start while Valkey is down. */
class ValkeyDirectory(client: RedisClient) : Directory, AutoCloseable {

  private val opened = LateConnection { client.connect() }
  private val connection get() = opened.get()

  override fun register(accountIds: Collection<Long>, nodeId: String, ttlSeconds: Long) {
    if (accountIds.isEmpty()) {
      return
    }

    val async = connection.async()
    val writes = accountIds.map { async.set(BusKeys.directory(it), nodeId, SetArgs.Builder.ex(ttlSeconds)) }
    LettuceFutures.awaitAll(WRITE_TIMEOUT, *writes.toTypedArray())
  }

  override fun remove(accountId: Long) {
    connection.sync().del(BusKeys.directory(accountId))
  }

  override fun nodeOf(accountId: Long): String? {
    return connection.sync().get(BusKeys.directory(accountId))
  }

  override fun close() {
    opened.close()
  }

  private companion object {
    val WRITE_TIMEOUT: Duration = Duration.ofSeconds(5)
  }
}
