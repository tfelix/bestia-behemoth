package net.bestia.zone.cluster.link

import java.util.concurrent.CompletableFuture

/** Answers the calls of one [topic] from other nodes. One bean per topic. */
interface LinkResponder {

  val topic: LinkTopic

  /**
   * Runs on a link thread, never on the tick, and must not wait there: an answer that needs the world or the
   * database completes the future later. A failure reaches the caller as a failed call.
   */
  fun answer(from: LinkPeer, payload: ByteArray): CompletableFuture<ByteArray>
}
