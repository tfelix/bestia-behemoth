package net.bestia.zone.cluster.ghost

import net.bestia.zone.cluster.link.LinkPeer
import net.bestia.zone.cluster.link.LinkReceiver
import net.bestia.zone.cluster.link.LinkTopic
import net.bestia.zone.cluster.relay.RoutingOutMessageHandler
import net.bestia.zone.ecs.core.World
import net.bestia.zone.message.Recipients
import org.springframework.stereotype.Component
import java.nio.ByteBuffer

/**
 * The owner's side: an event another node raised about an entity of this node goes to everyone who watches
 * the entity, also to the players of the node that raised it.
 */
@Component
class GhostEventReceiver(
  private val world: World,
  private val recipients: Recipients,
  private val routing: RoutingOutMessageHandler,
) : LinkReceiver {

  override val topic = LinkTopic.GHOST_EVENT

  override fun receive(from: LinkPeer, payload: ByteArray) {
    val buffer = ByteBuffer.wrap(payload)
    val entityId = buffer.long
    val envelope = ByteArray(buffer.remaining()).also { buffer.get(it) }

    world.post {
      // Gone since, or it changed its node on the way: nobody here watches it.
      if (isAlive(entityId) && !isGhost(entityId)) routing.sendEncoded(recipients.observersOf(this, entityId), envelope)
    }
  }
}
