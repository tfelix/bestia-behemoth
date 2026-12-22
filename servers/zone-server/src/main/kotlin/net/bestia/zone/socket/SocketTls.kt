package net.bestia.zone.socket

import io.github.oshai.kotlinlogging.KotlinLogging
import io.netty.buffer.ByteBufAllocator
import io.netty.handler.ssl.SslContext
import io.netty.handler.ssl.SslContextBuilder
import io.netty.handler.ssl.SslHandler
import java.io.File
import java.util.concurrent.TimeUnit

/**
 * Encrypts game connections with the certificate [SocketServerConfig] names. The files are read again when they change,
 * so a renewed certificate needs no restart.
 */
class SocketTls(
  private val config: SocketServerConfig,
  private val nanoTime: () -> Long = System::nanoTime,
) {

  private val certificate = File(config.tlsCertificate)
  private val key = File(config.tlsKey)

  private var context: SslContext? = null
  private var loadedFrom: Pair<Long, Long>? = null
  private var nextLookAt: Long? = null

  val isEnabled: Boolean = config.tlsCertificate.isNotBlank()

  init {
    require(isEnabled == config.tlsKey.isNotBlank()) {
      "socket.tls-certificate and socket.tls-key must be set together"
    }
  }

  /** Null while there is no usable certificate. The connection must be refused then, never served unencrypted. */
  @Synchronized
  fun newHandler(allocator: ByteBufAllocator): SslHandler? {
    refresh()

    return context?.newHandler(allocator)
  }

  private fun refresh() {
    val now = nanoTime()
    if (nextLookAt?.let { now - it < 0 } == true) return
    nextLookAt = now + LOOK_EVERY_NANOS

    val stamp = certificate.lastModified() to key.lastModified()
    if (context != null && stamp == loadedFrom) return

    try {
      context = SslContextBuilder.forServer(certificate, key).build()
      loadedFrom = stamp
      LOG.info { "Encrypting game connections with the certificate $certificate" }
    } catch (e: Exception) {
      val consequence = if (context == null) "refusing game connections" else "keeping the previous one"
      LOG.error(e) { "Cannot read the certificate $certificate with its key, $consequence" }
    }
  }

  private companion object {
    private val LOG = KotlinLogging.logger { }

    private val LOOK_EVERY_NANOS = TimeUnit.SECONDS.toNanos(30)
  }
}
