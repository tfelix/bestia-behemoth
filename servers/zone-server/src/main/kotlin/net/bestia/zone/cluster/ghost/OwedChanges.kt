package net.bestia.zone.cluster.ghost

import net.bestia.zone.ecs.codec.ValueCodec
import net.bestia.zone.ecs.core.World
import net.bestia.zone.util.EntityId
import org.springframework.stereotype.Component

/** Carries each [ChangeForOwner] to the node that simulates the entity. */
@Component
class OwedChanges : OwedToOwner {

  override val kind = 13

  override fun take(world: World, owed: (ghostId: EntityId, ownerNodeId: Int, payload: ByteArray) -> Unit) {
    world.takeOwed(ChangeForOwner::class).forEach { owed(it.entityId, it.ownerNodeId, ValueCodec.encode(it.due)) }
  }

  override fun give(world: World, entityId: EntityId, payload: ByteArray) {
    (ValueCodec.decode(payload) as ChangeForOwner).applyTo(world, entityId)
  }
}
