package net.bestia.bus.valkey

import io.lettuce.core.RedisClient
import io.lettuce.core.SetArgs
import net.bestia.bus.BusKeys
import net.bestia.bus.UsedLoginTokens
import java.time.Duration
import java.util.concurrent.TimeUnit

/** One key per token that sets only when absent. The connection opens on first use, so a zone can start while Valkey is down. */
class ValkeyUsedLoginTokens(client: RedisClient) : UsedLoginTokens, AutoCloseable {

  private val opened = lazy { client.connect() }
  private val connection by opened

  override fun claim(tokenId: String, ttlSeconds: Long): Boolean {
    val set = connection.async().set(BusKeys.usedLoginToken(tokenId), USED, SetArgs.Builder.nx().ex(ttlSeconds))

    // A login waits on this, so a Valkey that does not answer must fail fast and leave the decision to the caller.
    return set.get(ANSWER_WITHIN.toMillis(), TimeUnit.MILLISECONDS) == "OK"
  }

  override fun close() {
    if (opened.isInitialized()) connection.close()
  }

  private companion object {
    const val USED = "1"

    val ANSWER_WITHIN: Duration = Duration.ofSeconds(2)
  }
}
