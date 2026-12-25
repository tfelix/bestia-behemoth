package net.bestia.zone.socket

import io.micrometer.core.instrument.simple.SimpleMeterRegistry
import io.netty.buffer.Unpooled
import io.netty.channel.embedded.EmbeddedChannel
import net.bestia.protocol.EnvelopeProto
import net.bestia.zone.session.AuthenticationProcessor
import net.bestia.zone.session.HttpTicketService
import net.bestia.zone.session.LocalClientInbound
import org.junit.jupiter.api.Test
import org.springframework.context.ApplicationEventPublisher
import kotlin.test.assertEquals
import kotlin.test.assertFalse

class UnreadableBytesTest {

  private val meters = SimpleMeterRegistry()
  private val config = SocketServerConfig("127.0.0.1", 0, 30L, emptyList())
  private val context = ClientMessageHandlerContext(
    inbound = LocalClientInbound(ApplicationEventPublisher { }, InlineAccountTasks, HttpTicketService()),
    authProcessor = object : AuthenticationProcessor {
      override fun authenticate(msg: EnvelopeProto.Envelope) = AuthenticationProcessor.AuthenticationFailed
    },
    socketConfig = config,
    channelRegistry = ChannelRegistry(config),
    zoneReadinessService = ZoneReadinessService().apply { markReady() },
    httpTicketService = HttpTicketService(),
    version = "test",
    traffic = SocketTraffic(meters),
  )

  @Test
  fun `bytes that are no message end the connection as such, not as an error of the zone`() {
    val channel = EmbeddedChannel(ZoneChannelInitializer(context))
    val frameOfGarbage = byteArrayOf(0, 0, 0, 4, -1, -1, -1, -1)

    channel.writeInbound(Unpooled.wrappedBuffer(frameOfGarbage))

    assertFalse(channel.isOpen)
    assertEquals(1.0, meters.get("zone.socket.disconnects").tag("reason", "UNREADABLE_BYTES").counter().count())
  }
}
