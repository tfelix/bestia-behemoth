package net.bestia.zone.cluster.ghost

import net.bestia.zone.cluster.link.LinkPeer
import net.bestia.zone.cluster.link.LinkReceiver
import net.bestia.zone.cluster.link.LinkTopic
import net.bestia.zone.ecs.core.World
import org.springframework.stereotype.Component

@Component
class GhostImageReceiver(
  private val mirror: GhostMirror,
  private val world: World,
) : LinkReceiver {

  override val topic = LinkTopic.GHOST_IMAGE

  override fun receive(from: LinkPeer, payload: ByteArray) {
    val image = GhostImage.decode(payload)

    world.post { mirror.show(this, from.nodeId, image) }
  }
}
