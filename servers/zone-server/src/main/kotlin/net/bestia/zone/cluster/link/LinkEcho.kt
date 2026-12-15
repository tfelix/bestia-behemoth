package net.bestia.zone.cluster.link

import java.util.concurrent.CompletableFuture
import org.springframework.stereotype.Component

/** Sends a call back as it came, so a node can measure the way to a peer and back. */
@Component
class LinkEcho : LinkResponder {

  override val topic = LinkTopic.ECHO

  override fun answer(from: LinkPeer, payload: ByteArray): CompletableFuture<ByteArray> {
    return CompletableFuture.completedFuture(payload)
  }
}
