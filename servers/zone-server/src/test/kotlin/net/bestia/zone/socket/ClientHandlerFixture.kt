package net.bestia.zone.socket

import net.bestia.zone.session.LocalClientInbound
import io.netty.channel.embedded.EmbeddedChannel
import net.bestia.account.Authority
import net.bestia.protocol.AuthenticationProto
import net.bestia.protocol.EnvelopeProto
import net.bestia.zone.session.AuthenticationProcessor
import net.bestia.zone.session.HttpTicketService
import net.bestia.zone.message.MessageEnvelopeReceivedEvent
import org.springframework.context.ApplicationEventPublisher

/**
 * One [ClientMessageHandler] on an [EmbeddedChannel], with any token accepted and every event recorded.
 * [onMessage] stands in for the dispatch that a received message reaches.
 */
class ClientHandlerFixture(
  private val handshakes: HandshakeLane = HandshakeLane(threads = 0),
  private val whileAuthenticating: () -> Unit = {},
  private val onMessage: (MessageEnvelopeReceivedEvent) -> Unit = {},
) {

  val events = mutableListOf<Any>()

  private val tickets = HttpTicketService()

  val registry = ChannelRegistry(SocketServerConfig("127.0.0.1", 0, 30L, emptyList()))

  val channel = EmbeddedChannel(ClientMessageHandler(context()))

  fun authenticate(protocolVersion: Int = CURRENT_PROTOCOL_VERSION) {
    val authentication = AuthenticationProto.Authentication.newBuilder()
      .setToken("faked")
      .setProtocolVersion(protocolVersion)

    channel.writeInbound(EnvelopeProto.Envelope.newBuilder().setAuthentication(authentication).build())
  }

  fun disconnectReason(): String? {
    while (true) {
      val out = channel.readOutbound<EnvelopeProto.Envelope>() ?: return null
      if (out.hasDisconnected()) return out.disconnected.reason
    }
  }

  private fun context(): ClientMessageHandlerContext {
    return ClientMessageHandlerContext(
      inbound = LocalClientInbound(ApplicationEventPublisher { event ->
        events.add(event)
        if (event is MessageEnvelopeReceivedEvent) onMessage(event)
      }, InlineAccountTasks, tickets),
      authProcessor = object : AuthenticationProcessor {
        override fun authenticate(msg: EnvelopeProto.Envelope): AuthenticationProcessor.Authentication {
          whileAuthenticating()
          return AuthenticationProcessor.AuthenticationSuccess(ACCOUNT_ID, setOf(Authority.MAP_MOVE))
        }
      },
      socketConfig = SocketServerConfig("127.0.0.1", 0, 30L, emptyList()),
      channelRegistry = registry,
      zoneReadinessService = ZoneReadinessService().apply { markReady() },
      httpTicketService = tickets,
      version = "test",
      handshakes = handshakes,
    )
  }

  companion object {
    const val ACCOUNT_ID = 42L
    val CURRENT_PROTOCOL_VERSION = AuthenticationProto.ProtocolVersion.PROTOCOL_VERSION_CURRENT.number
  }
}
