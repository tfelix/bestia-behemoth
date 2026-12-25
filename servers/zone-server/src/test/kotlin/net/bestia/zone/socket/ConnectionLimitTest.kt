package net.bestia.zone.socket

import net.bestia.zone.session.LocalClientInbound
import io.netty.channel.embedded.EmbeddedChannel
import net.bestia.protocol.EnvelopeProto
import net.bestia.zone.session.AuthenticationProcessor
import net.bestia.zone.session.HttpTicketService
import org.junit.jupiter.api.Test
import org.springframework.context.ApplicationEventPublisher
import java.util.concurrent.TimeUnit
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * Every open connection costs a handler, buffers and an authentication timer, so one address cannot hold an
 * unbounded number of them. Every EmbeddedChannel reports the same remote address, so these all count as one.
 */
class ConnectionLimitTest {

  private val initializer = ZoneChannelInitializer(
    ClientMessageHandlerContext(
      inbound = LocalClientInbound(ApplicationEventPublisher { }, InlineAccountTasks, HttpTicketService()),
      authProcessor = object : AuthenticationProcessor {
        override fun authenticate(msg: EnvelopeProto.Envelope) = AuthenticationProcessor.AuthenticationFailed
      },
      socketConfig = SocketServerConfig("127.0.0.1", 0, 30L, emptyList(), maxConnectionsPerAddress = 2),
      channelRegistry = ChannelRegistry(SocketServerConfig("127.0.0.1", 0, 30L, emptyList())),
      zoneReadinessService = ZoneReadinessService().apply { markReady() },
      httpTicketService = HttpTicketService(),
      version = "test"
    )
  )

  @Test
  fun `connections from one address beyond the cap are closed`() {
    val first = EmbeddedChannel(initializer)
    val second = EmbeddedChannel(initializer)
    val third = EmbeddedChannel(initializer)

    assertTrue(first.isActive)
    assertTrue(second.isActive)
    assertFalse(third.isActive)
  }

  @Test
  fun `an address that reconnects too fast is refused until the minute is over`() {
    var now = 0L
    val limit = ConnectionLimitHandler(maxPerAddress = 10, newPerMinute = 2, nanoTime = { now })
    repeat(2) { EmbeddedChannel(limit).close() }

    assertFalse(EmbeddedChannel(limit).isActive)

    now = TimeUnit.MINUTES.toNanos(1)
    assertTrue(EmbeddedChannel(limit).isActive)
  }

  @Test
  fun `a closed connection frees its place`() {
    val first = EmbeddedChannel(initializer)
    EmbeddedChannel(initializer)

    first.close()

    assertTrue(EmbeddedChannel(initializer).isActive)
  }
}
