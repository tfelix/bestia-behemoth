package net.bestia.zone.cluster.ghost

import net.bestia.zone.cluster.link.LinkTopic
import net.bestia.zone.cluster.link.NodeLink
import net.bestia.zone.message.EventsAboutGhosts
import net.bestia.zone.message.SMSG
import net.bestia.zone.util.EntityId
import org.springframework.stereotype.Component
import java.nio.ByteBuffer

/** Sends an event about a ghost to its owner, see [GhostEventReceiver]. One that does not leave is not seen. */
@Component
class GhostEvents(
  private val link: NodeLink,
) : EventsAboutGhosts {

  override fun tellOwner(ownerNodeId: Int, entityId: EntityId, msg: SMSG) {
    val envelope = msg.toBnetEnvelope().toByteArray()
    val payload = ByteBuffer.allocate(Long.SIZE_BYTES + envelope.size).putLong(entityId).put(envelope).array()

    link.send(ownerNodeId, LinkTopic.GHOST_EVENT, payload)
  }
}
