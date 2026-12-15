package net.bestia.zone.cluster.watch

import net.bestia.zone.cluster.link.LinkPeer
import net.bestia.zone.cluster.link.LinkReceiver
import net.bestia.zone.cluster.link.LinkTopic
import net.bestia.zone.cluster.relay.RelayCodec
import net.bestia.zone.cluster.relay.RoutingOutMessageHandler
import org.springframework.stereotype.Component

/**
 * The viewer's side of the link: what the owner of a chunk shows this node's players. It goes on to their
 * connections as it came, also after the player let the chunk go: the last of it tells the client what vanished.
 */
@Component
class ChunkViewOutReceiver(
  private val routing: RoutingOutMessageHandler,
  private val shown: ShownEntities,
) : LinkReceiver {

  override val topic = LinkTopic.CHUNK_VIEW_OUT

  override fun receive(from: LinkPeer, payload: ByteArray) {
    val frames = RelayCodec.toClients(payload)

    shown.record(from.nodeId, frames)
    routing.passOn(frames)
  }
}
