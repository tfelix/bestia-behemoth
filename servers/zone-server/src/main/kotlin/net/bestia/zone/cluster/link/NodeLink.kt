package net.bestia.zone.cluster.link

import java.util.concurrent.CompletableFuture

/**
 * How this node talks to the other zone nodes.
 *
 * The link keeps nothing for a peer it cannot reach. Whoever sends decides what a lost message means: state is
 * sent again when the peer is back, a call fails.
 */
interface NodeLink {

  /**
   * Messages of one stream reach [to] in the order they were sent.
   *
   * @return false when [to] is not connected or does not keep up; the message is gone
   */
  fun send(to: Int, topic: LinkTopic, payload: ByteArray): Boolean

  /** Fails when [to] is not connected, does not answer in time, or its responder threw. */
  fun call(to: Int, topic: LinkTopic, payload: ByteArray): CompletableFuture<ByteArray>

  /** The peers a message can be sent to right now, this node not among them. */
  fun connectedPeers(): Set<LinkPeer>
}
