package net.bestia.zone.cluster.news

import io.github.oshai.kotlinlogging.KotlinLogging
import net.bestia.zone.cluster.LostNodeExit
import net.bestia.zone.cluster.link.LinkPeer
import net.bestia.zone.cluster.link.LinkReceiver
import net.bestia.zone.cluster.link.LinkTopic
import net.bestia.zone.ecs.codec.ValueCodec
import net.bestia.zone.ecs.core.WorldView
import org.springframework.stereotype.Component

@Component
class NodeNewsReceiver(
  private val listeners: List<NewsListener<*>>,
  private val world: WorldView,
  private val inbox: NewsInbox,
  private val exit: LostNodeExit,
) : LinkReceiver {

  override val topic = LinkTopic.NODE_NEWS

  override fun receive(from: LinkPeer, payload: ByteArray) {
    val frame = NewsFrame.decode(payload)
    if (frame.tellsOfDroppedNews) {
      exit.startAnew("Node ${from.nodeId} dropped news this node never heard. Its registries are out of date for good.")
      return
    }
    if (!inbox.isNext(from.nodeId, frame)) return

    val news = ValueCodec.decode(frame.news) ?: return
    val listener = listeners.firstOrNull { it.hears.isInstance(news) }
    if (listener == null) {
      LOG.warn { "Nothing hears ${news::class.simpleName} from node ${from.nodeId}" }
      return
    }

    // Posted one by one, so two changes of a node arrive in the order it made them.
    world.post { hand(listener, news) }
  }

  @Suppress("UNCHECKED_CAST")
  private fun hand(listener: NewsListener<*>, news: Any) {
    (listener as NewsListener<Any>).heard(news)
  }

  private companion object {
    val LOG = KotlinLogging.logger { }
  }
}
