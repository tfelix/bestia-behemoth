package net.bestia.bus.valkey

import java.time.Duration

/**
 * A connection that opens on first use, so that a server can start while Valkey is down. After a failed try the
 * others fail at once for [RETRY_PAUSE], or every caller would wait out a connect timeout of its own, one by one.
 */
internal class LateConnection<C : AutoCloseable>(private val open: () -> C) : AutoCloseable {

  @Volatile
  private var opened: C? = null

  private var failure: RuntimeException? = null
  private var failedAtNanos = 0L

  fun get(): C {
    return opened ?: openOnce()
  }

  @Synchronized
  private fun openOnce(): C {
    opened?.let { return it }
    failure?.let { if (System.nanoTime() - failedAtNanos < RETRY_PAUSE.toNanos()) throw it }

    try {
      return open().also {
        opened = it
        failure = null
      }
    } catch (e: RuntimeException) {
      failure = e
      failedAtNanos = System.nanoTime()
      throw e
    }
  }

  @Synchronized
  override fun close() {
    opened?.close()
  }

  private companion object {
    val RETRY_PAUSE: Duration = Duration.ofSeconds(1)
  }
}
