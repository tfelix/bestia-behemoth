package net.bestia.zone.cluster.news

import io.github.oshai.kotlinlogging.KotlinLogging
import net.bestia.zone.cluster.link.LinkPeer
import net.bestia.zone.cluster.link.LinkTopic
import net.bestia.zone.cluster.link.NodeLink
import net.bestia.zone.ecs.codec.ValueCodec
import org.springframework.stereotype.Component

/**
 * Tells the other nodes of a change to a registry that every node keeps whole in memory. The node that makes
 * the change also writes the row.
 *
 * A node hears each news once and in the order they were told, also over a break of the link: news are kept
 * until the node confirms them. A node that starts later hears nothing of before: it reads the rows at boot.
 */
@Component
class NodeNews(
  private val link: NodeLink,
  private val nanoTime: () -> Long = System::nanoTime,
  private val maxKept: Int = NewsOutbox.MAX_KEPT,
) {

  /** By node id. A node gets its outbox with the first news it could hear. */
  private val outboxes = HashMap<Int, NewsOutbox>()

  /** [news] is a value the codec accepts; the [NewsListener] that hears its type gets it on every other node. */
  @Synchronized
  fun tell(news: Any) {
    val connected = link.connectedPeers()
    connected.forEach(::outboxOf)
    if (outboxes.isEmpty()) return

    val payload = ValueCodec.encode(news)
    val reachable = connected.mapTo(HashSet()) { it.nodeId }

    for ((nodeId, outbox) in outboxes) {
      val wasComplete = !outbox.droppedNews
      val frame = outbox.keep(payload, nanoTime())

      if (frame == null && wasComplete) {
        LOG.error { "Node $nodeId was away for more than $maxKept news. It is told to start anew when it is back." }
      }
      // A frame that does not leave stays in the outbox and goes with the next round.
      if (frame != null && nodeId in reachable) link.send(nodeId, LinkTopic.NODE_NEWS, frame)
    }
  }

  @Synchronized
  fun confirmed(by: LinkPeer, streamId: Long, upToSeq: Long) {
    outboxes[by.nodeId]?.takeIf { it.incarnation == by.incarnation }?.confirmed(streamId, upToSeq)
  }

  /** Called by [NodeNewsClock]. */
  @Synchronized
  fun sendAgain() {
    for (peer in link.connectedPeers()) {
      val outbox = outboxes[peer.nodeId] ?: continue
      if (outbox.incarnation != peer.incarnation) {
        outboxes.remove(peer.nodeId)
        continue
      }

      for (frame in outbox.toSendAgain(nanoTime())) {
        if (!link.send(peer.nodeId, LinkTopic.NODE_NEWS, frame)) break
      }
    }
  }

  private fun outboxOf(peer: LinkPeer): NewsOutbox {
    val held = outboxes[peer.nodeId]
    if (held != null && held.incarnation == peer.incarnation) return held

    return NewsOutbox(peer.incarnation, maxKept).also { outboxes[peer.nodeId] = it }
  }

  private companion object {
    val LOG = KotlinLogging.logger { }
  }
}
