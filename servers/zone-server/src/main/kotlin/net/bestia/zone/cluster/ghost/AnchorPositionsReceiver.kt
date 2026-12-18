package net.bestia.zone.cluster.ghost

import net.bestia.zone.cluster.link.LinkPeer
import net.bestia.zone.cluster.link.LinkReceiver
import net.bestia.zone.cluster.link.LinkTopic
import net.bestia.zone.ecs.core.World
import org.springframework.stereotype.Component

@Component
class AnchorPositionsReceiver(
  private val feed: AnchorFeed,
  private val world: World,
) : LinkReceiver {

  override val topic = LinkTopic.ANCHOR_POSITIONS

  override fun receive(from: LinkPeer, payload: ByteArray) {
    world.post { feed.heard(from.nodeId, payload) }
  }
}
