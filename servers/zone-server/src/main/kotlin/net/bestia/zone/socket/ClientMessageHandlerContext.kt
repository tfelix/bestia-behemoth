package net.bestia.zone.socket

import net.bestia.zone.session.AuthenticationProcessor
import net.bestia.zone.session.ClientInbound
import net.bestia.zone.session.HttpTicketService
import org.springframework.beans.factory.annotation.Value
import org.springframework.context.annotation.Profile
import org.springframework.stereotype.Component

@Component
@Profile("!no-socket")
class ClientMessageHandlerContext(
  val inbound: ClientInbound,
  val authProcessor: AuthenticationProcessor,
  val socketConfig: SocketServerConfig,
  val channelRegistry: ChannelRegistry,
  val zoneReadinessService: ZoneReadinessService,
  val httpTicketService: HttpTicketService,
  @Value("\${zone.version}")
  val version: String,
  val traffic: SocketTraffic = SocketTraffic(),
  val handshakes: HandshakeLane = HandshakeLane(threads = 0),
) {

  /** Shared with the outbound side, so one setting governs the log in both directions. */
  val logFilter = EnvelopeLogFilter(socketConfig.filterLogMessages)
}
