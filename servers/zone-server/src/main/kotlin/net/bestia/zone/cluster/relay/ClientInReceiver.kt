package net.bestia.zone.cluster.relay

import io.github.oshai.kotlinlogging.KotlinLogging
import net.bestia.protocol.EnvelopeProto.Envelope
import net.bestia.zone.cluster.link.LinkPeer
import net.bestia.zone.cluster.link.LinkReceiver
import net.bestia.zone.cluster.link.LinkTopic
import net.bestia.zone.cluster.link.NodeLink
import net.bestia.zone.message.UnknownBnetMessageException
import net.bestia.zone.session.LocalClientInbound
import org.springframework.stereotype.Component

/** The sim side: a message of a client that plays here and is connected to a gateway. */
@Component
class ClientInReceiver(
  private val remote: RemoteSessions,
  private val local: LocalClientInbound,
  private val link: NodeLink,
  private val moving: MovingSessions,
) : LinkReceiver {

  override val topic = LinkTopic.CLIENT_IN

  override fun receive(from: LinkPeer, payload: ByteArray) {
    val message = RelayCodec.fromClient(payload)
    val isFromItsGateway = remote.isFrom(message.accountId, from)
    if (isFromItsGateway || !moving.cameFrom(message.accountId, from.nodeId)) {
      // The session is on its way to another node or there already: that node gets the message.
      if (moving.take(message.accountId, message.envelope) || !isFromItsGateway) return
    }

    try {
      local.received(message.accountId, Envelope.parseFrom(message.envelope))
    } catch (e: Exception) {
      // What a socket does with a message it cannot handle: tell the client and end the connection.
      val reason = if (e is UnknownBnetMessageException) "UNKNOWN_MESSAGE" else "INTERNAL_SERVER_ERROR"
      LOG.warn(e) { "Could not take a relayed message of account ${message.accountId}; closing its connection" }
      link.send(from.nodeId, LinkTopic.CLIENT_CLOSE, RelayCodec.encode(RelayMessage.Close(message.accountId, reason)))
    }
  }

  private companion object {
    private val LOG = KotlinLogging.logger { }
  }
}
