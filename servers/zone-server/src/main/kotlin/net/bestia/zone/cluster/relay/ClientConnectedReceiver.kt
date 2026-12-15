package net.bestia.zone.cluster.relay

import net.bestia.zone.cluster.link.LinkPeer
import net.bestia.zone.cluster.link.LinkReceiver
import net.bestia.zone.cluster.link.LinkTopic
import net.bestia.zone.cluster.link.NodeLink
import net.bestia.zone.message.ClientSockets
import net.bestia.zone.session.HttpTicketService
import net.bestia.zone.session.LocalClientInbound
import org.springframework.stereotype.Component

/**
 * The sim side: an account connected on a gateway and plays here. Whatever connection the account had before,
 * on this node or through another gateway, is ended first, so an account has one connection in the whole cluster.
 */
@Component
class ClientConnectedReceiver(
  private val remote: RemoteSessions,
  private val local: LocalClientInbound,
  private val sockets: ClientSockets,
  private val tickets: HttpTicketService,
  private val link: NodeLink,
) : LinkReceiver {

  override val topic = LinkTopic.CLIENT_CONNECTED

  override fun receive(from: LinkPeer, payload: ByteArray) {
    val report = RelayCodec.connected(payload)
    val accountId = report.accountId

    val before = remote.gatewayOf(accountId)
    remote.connected(accountId, from)

    when {
      before != null && before != from -> {
        val close = RelayMessage.Close(accountId, RelayingClientInbound.OTHER_CONNECTION)
        link.send(before.nodeId, LinkTopic.CLIENT_CLOSE, RelayCodec.encode(close))
        local.disconnected(accountId)
      }

      // The gateway reports the connection anew, after a hold: what the account had here is out of step.
      before == from -> local.disconnected(accountId)

      before == null && sockets.isConnected(accountId) -> {
        // Its own goodbye finds the account remote by now and stays silent, so the session is ended here.
        sockets.disconnect(accountId, RelayingClientInbound.OTHER_CONNECTION)
        local.disconnected(accountId)
      }
    }

    tickets.adopt(accountId, report.httpTicket)
    local.connected(accountId, report.authorities)
  }
}
