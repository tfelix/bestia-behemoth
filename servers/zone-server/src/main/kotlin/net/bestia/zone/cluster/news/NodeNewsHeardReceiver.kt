package net.bestia.zone.cluster.news

import net.bestia.zone.cluster.link.LinkPeer
import net.bestia.zone.cluster.link.LinkReceiver
import net.bestia.zone.cluster.link.LinkTopic
import org.springframework.stereotype.Component
import java.nio.ByteBuffer

@Component
class NodeNewsHeardReceiver(
  private val news: NodeNews,
) : LinkReceiver {

  override val topic = LinkTopic.NODE_NEWS_HEARD

  override fun receive(from: LinkPeer, payload: ByteArray) {
    val buffer = ByteBuffer.wrap(payload)

    news.confirmed(from, streamId = buffer.long, upToSeq = buffer.long)
  }
}
