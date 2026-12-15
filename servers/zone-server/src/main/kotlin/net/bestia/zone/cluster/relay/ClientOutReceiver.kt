package net.bestia.zone.cluster.relay

import net.bestia.zone.cluster.link.LinkPeer
import net.bestia.zone.cluster.link.LinkReceiver
import net.bestia.zone.cluster.link.LinkTopic
import net.bestia.zone.message.ClientSockets
import org.springframework.stereotype.Component

/** The gateway side: writes what a sim node sends for this node's clients to their sockets. */
@Component
class ClientOutReceiver(
  private val routes: GatewayRoutes,
  private val sockets: ClientSockets,
) : LinkReceiver {

  override val topic = LinkTopic.CLIENT_OUT

  override fun receive(from: LinkPeer, payload: ByteArray) {
    val message = RelayCodec.toClients(payload)

    // Only the node an account plays on may write to it; anything else is left over from before a move.
    val accountIds = message.accountIds.filter { routes.simNodeOf(it) == from.nodeId }
    if (accountIds.isEmpty()) return

    message.envelopes.forEach { envelope -> sockets.writeEncoded(accountIds, envelope, message.skipBusy) }
  }
}
