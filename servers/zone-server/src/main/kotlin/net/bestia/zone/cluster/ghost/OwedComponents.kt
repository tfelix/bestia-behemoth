package net.bestia.zone.cluster.ghost

import net.bestia.zone.ecs.codec.ComponentCodec
import net.bestia.zone.ecs.core.World
import net.bestia.zone.util.EntityId
import org.springframework.stereotype.Component

/** Carries each [ComponentDue] to the node that simulates the entity. */
@Component
class OwedComponents : OwedToOwner {

  override val kind = 8

  override fun take(world: World, owed: (ghostId: EntityId, ownerNodeId: Int, payload: ByteArray) -> Unit) {
    world.takeOwed(ComponentDue::class).forEach { owed(it.entityId, it.ownerNodeId, ComponentCodec.encode(it.due.component)) }
  }

  override fun give(world: World, entityId: EntityId, payload: ByteArray) {
    world.add(entityId, ComponentCodec.decode(payload))
  }
}
