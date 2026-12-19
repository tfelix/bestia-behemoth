package net.bestia.zone.cluster.news

import io.github.oshai.kotlinlogging.KotlinLogging
import net.bestia.zone.cluster.link.LinkTopic
import net.bestia.zone.cluster.link.NodeLink
import net.bestia.zone.ecs.codec.ValueCodec
import org.springframework.stereotype.Component

/**
 * Tells the other nodes of a change to a registry that every node keeps whole in memory. The node that makes
 * the change also writes the row. A node that misses the news reads the row at its next boot.
 */
@Component
class NodeNews(
  private val link: NodeLink,
) {

  /** [news] is a value the codec accepts; the [NewsListener] that hears its type gets it on every other node. */
  fun tell(news: Any) {
    val peers = link.connectedPeers()
    if (peers.isEmpty()) return

    val payload = ValueCodec.encode(news)
    for (peer in peers) {
      if (!link.send(peer.nodeId, LinkTopic.NODE_NEWS, payload)) {
        LOG.warn { "Node ${peer.nodeId} did not take ${news::class.simpleName}; it is stale there until its restart" }
      }
    }
  }

  private companion object {
    val LOG = KotlinLogging.logger { }
  }
}
