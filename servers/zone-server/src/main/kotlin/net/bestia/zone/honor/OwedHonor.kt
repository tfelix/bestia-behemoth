package net.bestia.zone.honor

import net.bestia.zone.cluster.ghost.OwedToOwner
import net.bestia.zone.ecs.core.World
import net.bestia.zone.util.EntityId
import org.springframework.stereotype.Component
import java.nio.ByteBuffer

/** Honor that a master of another node won or lost on this node. Its own node keeps its ledger. */
@Component
class OwedHonor(
  private val honor: HonorService,
) : OwedToOwner {

  override val kind = 7

  override fun take(world: World, owed: (ghostId: EntityId, ownerNodeId: Int, payload: ByteArray) -> Unit) {
    world.takeOwed(HonorDue::class).forEach {
      owed(it.entityId, it.ownerNodeId, ByteBuffer.allocate(Int.SIZE_BYTES).putInt(it.due.amount).array())
    }
  }

  override fun give(world: World, entityId: EntityId, payload: ByteArray) {
    honor.changeGlobal(world, entityId, ByteBuffer.wrap(payload).int)
  }
}
