package net.bestia.zone.cluster.relay

import net.bestia.zone.cluster.link.LinkPeer
import net.bestia.zone.cluster.link.LinkReceiver
import net.bestia.zone.cluster.link.LinkTopic
import net.bestia.zone.message.ClientSockets
import org.springframework.stereotype.Component

/** The gateway side: a sim node ends the connection of an account that plays on it, for a kick or an overflow. */
@Component
class ClientCloseReceiver(
  private val routes: GatewayRoutes,
  private val sockets: ClientSockets,
) : LinkReceiver {

  override val topic = LinkTopic.CLIENT_CLOSE

  override fun receive(from: LinkPeer, payload: ByteArray) {
    val close = RelayCodec.close(payload)
    if (routes.simNodeOf(close.accountId) != from.nodeId) return

    sockets.disconnect(close.accountId, close.reason)
  }
}
