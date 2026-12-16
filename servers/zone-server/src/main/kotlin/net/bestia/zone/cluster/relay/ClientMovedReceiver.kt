package net.bestia.zone.cluster.relay

import net.bestia.zone.cluster.link.LinkPeer
import net.bestia.zone.cluster.link.LinkReceiver
import net.bestia.zone.cluster.link.LinkTopic
import net.bestia.zone.cluster.link.NodeLink
import net.bestia.zone.message.ClientSockets
import org.springframework.stereotype.Component

/** The gateway side: an account connected here walked onto another node's ground and plays there now. */
@Component
class ClientMovedReceiver(
  private val routes: GatewayRoutes,
  private val sockets: ClientSockets,
  private val link: NodeLink,
) : LinkReceiver {

  override val topic = LinkTopic.CLIENT_MOVED

  override fun receive(from: LinkPeer, payload: ByteArray) {
    val report = RelayCodec.connected(payload)
    val accountId = report.accountId

    if (!sockets.isConnected(accountId)) {
      // It went away during the change, and the node it played on then could not say so to the new one.
      routes.forget(accountId)
      link.send(from.nodeId, LinkTopic.CLIENT_DISCONNECTED, RelayCodec.encode(RelayMessage.Disconnected(accountId)))
      return
    }

    routes.route(accountId, from.nodeId, report.authorities)
  }
}
