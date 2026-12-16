package net.bestia.zone.battle

import net.bestia.zone.cluster.ghost.OwedToOwner
import net.bestia.zone.ecs.core.World
import net.bestia.zone.util.EntityId
import org.springframework.stereotype.Component
import java.nio.ByteBuffer

/** Heals that entities of this node gave to an entity of another node. */
@Component
class OwedHeal : OwedToOwner {

  override val kind = 2

  override fun take(world: World, owed: (ghostId: EntityId, ownerNodeId: Int, payload: ByteArray) -> Unit) {
    world.takeOwed(HealDue::class).forEach {
      owed(it.entityId, it.ownerNodeId, ByteBuffer.allocate(Int.SIZE_BYTES).putInt(it.due.amount).array())
    }
  }

  override fun give(world: World, entityId: EntityId, payload: ByteArray) {
    Healing.heal(world, entityId, ByteBuffer.wrap(payload).int)
  }
}
