package net.bestia.zone.item.ecs

import net.bestia.zone.cluster.link.LinkPeer
import net.bestia.zone.cluster.link.LinkReceiver
import net.bestia.zone.cluster.link.LinkTopic
import net.bestia.zone.ecs.codec.ValueCodec
import net.bestia.zone.ecs.core.World
import org.springframework.stereotype.Component

@Component
class InventoryPatchReceiver(
  private val world: World,
) : LinkReceiver {

  override val topic = LinkTopic.INVENTORY_PATCH

  override fun receive(from: LinkPeer, payload: ByteArray) {
    val patch = ValueCodec.decode(payload) as InventoryPatch

    world.post {
      // Sent to every node when the sender did not know the bag: only the node that simulates it acts.
      if (isAlive(patch.entityId) && !isGhost(patch.entityId)) patch.applyTo(this)
    }
  }
}
