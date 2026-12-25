package net.bestia.zone.socket

import io.github.oshai.kotlinlogging.KotlinLogging
import io.netty.channel.Channel
import io.netty.channel.ChannelHandler
import io.netty.channel.ChannelHandlerContext
import io.netty.channel.ChannelInboundHandlerAdapter
import io.netty.util.AttributeKey
import java.net.InetSocketAddress
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

/**
 * Caps the concurrent and the new connections from one address, see [ClientNetwork]. Shared by every channel of the
 * server, so it is first in each pipeline and a refused connection never reaches the handlers behind it.
 *
 * Counts the address the socket sees: if a TCP proxy is ever put in front of the game socket, this needs the
 * proxy protocol, or every player shares the proxy's address.
 */
@ChannelHandler.Sharable
class ConnectionLimitHandler(
  private val maxPerAddress: Int,
  private val newPerMinute: Int = Int.MAX_VALUE,
  private val traffic: SocketTraffic = SocketTraffic(),
  private val nanoTime: () -> Long = System::nanoTime,
) : ChannelInboundHandlerAdapter() {

  private val connectionsByAddress = ConcurrentHashMap<String, Int>()

  /** The connections of the running minute. A new minute starts with a new map, so no address is kept for long. */
  private class Minute(val startedAt: Long) {
    val byAddress = ConcurrentHashMap<String, Int>()
  }

  private val minute = AtomicReference(Minute(nanoTime()))

  override fun channelActive(ctx: ChannelHandlerContext) {
    val address = addressOf(ctx.channel())

    if (isTooOften(address) || !takePlace(address)) {
      // The address only at debug: production logs at info, where players' addresses must not be kept.
      LOG.info { "Refusing a connection: its address holds too many or opens them too fast" }
      LOG.debug { "Refused connection came from $address" }
      traffic.refusedPerAddress()
      ctx.close()
      return
    }

    ctx.channel().attr(ADMITTED).set(true)
    super.channelActive(ctx)
  }

  override fun channelInactive(ctx: ChannelHandlerContext) {
    if (ctx.channel().attr(ADMITTED).getAndSet(false) == true) {
      connectionsByAddress.computeIfPresent(addressOf(ctx.channel())) { _, count -> (count - 1).takeIf { it > 0 } }
    }

    super.channelInactive(ctx)
  }

  private fun isTooOften(address: String): Boolean {
    val now = nanoTime()
    val running = minute.updateAndGet { if (now - it.startedAt >= MINUTE_NANOS) Minute(now) else it }

    return running.byAddress.merge(address, 1, Int::plus)!! > newPerMinute
  }

  private fun takePlace(address: String): Boolean {
    var admitted = false

    connectionsByAddress.compute(address) { _, count ->
      val current = count ?: 0
      if (current < maxPerAddress) {
        admitted = true
        current + 1
      } else {
        current
      }
    }

    return admitted
  }

  private fun addressOf(channel: Channel): String {
    val remote = channel.remoteAddress()
    val address = (remote as? InetSocketAddress)?.address ?: return remote.toString()

    return ClientNetwork.of(address)
  }

  private companion object {
    private val LOG = KotlinLogging.logger { }
    private val MINUTE_NANOS = TimeUnit.MINUTES.toNanos(1)
    private val ADMITTED: AttributeKey<Boolean> = AttributeKey.valueOf("connectionLimitAdmitted")
  }
}
