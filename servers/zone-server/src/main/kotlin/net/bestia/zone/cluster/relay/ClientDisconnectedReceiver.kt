package net.bestia.zone.cluster.relay

import net.bestia.zone.cluster.link.LinkPeer
import net.bestia.zone.cluster.link.LinkReceiver
import net.bestia.zone.cluster.link.LinkTopic
import net.bestia.zone.session.LocalClientInbound
import org.springframework.stereotype.Component

/** The sim side: the connection of an account that plays here ended on its gateway. */
@Component
class ClientDisconnectedReceiver(
  private val remote: RemoteSessions,
  private val local: LocalClientInbound,
) : LinkReceiver {

  override val topic = LinkTopic.CLIENT_DISCONNECTED

  override fun receive(from: LinkPeer, payload: ByteArray) {
    val accountId = RelayCodec.disconnected(payload).accountId

    // False when the account came back through another connection meanwhile: that session stays.
    if (remote.disconnected(accountId, from)) local.disconnected(accountId)
  }
}
