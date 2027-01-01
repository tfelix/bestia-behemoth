package net.bestia.zone.cluster.news

import net.bestia.zone.cluster.link.LinkTopic
import net.bestia.zone.cluster.link.NodeLink
import net.bestia.zone.config.SchedulingConfig
import org.springframework.scheduling.annotation.Scheduled
import org.springframework.stereotype.Component
import java.nio.ByteBuffer

/** Confirms the news this node heard, and sends the news again that no node confirmed. */
@Component
class NodeNewsClock(
  private val news: NodeNews,
  private val inbox: NewsInbox,
  private val link: NodeLink,
) {

  @Scheduled(fixedDelay = ROUND_MILLIS, scheduler = SchedulingConfig.CLUSTER_CLOCKS)
  fun round() {
    // A confirmation that gets lost is owed again when the sender repeats its news.
    for (heard in inbox.takeConfirmations()) {
      val payload = ByteBuffer.allocate(2 * Long.SIZE_BYTES).putLong(heard.streamId).putLong(heard.upToSeq).array()
      link.send(heard.nodeId, LinkTopic.NODE_NEWS_HEARD, payload)
    }

    news.sendAgain()
  }

  companion object {
    const val ROUND_MILLIS = 500L
  }
}
