package net.bestia.zone.cluster.ghost

import net.bestia.zone.cluster.link.LinkPeer
import net.bestia.zone.cluster.link.LinkReceiver
import net.bestia.zone.cluster.link.LinkTopic
import net.bestia.zone.ecs.core.World
import org.springframework.stereotype.Component
import java.nio.ByteBuffer

@Component
class GhostGoneReceiver(
  private val mirror: GhostMirror,
  private val world: World,
) : LinkReceiver {

  override val topic = LinkTopic.GHOST_GONE

  override fun receive(from: LinkPeer, payload: ByteArray) {
    val entityId = ByteBuffer.wrap(payload).long

    world.post { mirror.drop(this, entityId) }
  }
}
