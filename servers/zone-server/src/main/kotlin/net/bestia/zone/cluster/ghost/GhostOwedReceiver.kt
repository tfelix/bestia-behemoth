package net.bestia.zone.cluster.ghost

import net.bestia.zone.cluster.link.LinkPeer
import net.bestia.zone.cluster.link.LinkReceiver
import net.bestia.zone.cluster.link.LinkTopic
import net.bestia.zone.ecs.core.World
import org.springframework.stereotype.Component

@Component
class GhostOwedReceiver(
  private val dues: GhostDues,
  private val world: World,
) : LinkReceiver {

  override val topic = LinkTopic.GHOST_OWED

  override fun receive(from: LinkPeer, payload: ByteArray) {
    world.post { dues.arrived(this, payload) }
  }
}
