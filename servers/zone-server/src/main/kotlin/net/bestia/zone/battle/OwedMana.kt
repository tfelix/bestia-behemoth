package net.bestia.zone.battle

import net.bestia.zone.battle.ecs.status.Mana
import net.bestia.zone.cluster.ghost.OwedToOwner
import net.bestia.zone.ecs.core.World
import net.bestia.zone.util.EntityId
import org.springframework.stereotype.Component
import java.nio.ByteBuffer

/** Mana that entities of this node gave to or took from an entity of another node. */
@Component
class OwedMana : OwedToOwner {

  override val kind = 4

  override fun take(world: World, owed: (ghostId: EntityId, ownerNodeId: Int, payload: ByteArray) -> Unit) {
    world.takeOwed(ManaDue::class).forEach {
      owed(it.entityId, it.ownerNodeId, ByteBuffer.allocate(Int.SIZE_BYTES).putInt(it.due.delta).array())
    }
  }

  override fun give(world: World, entityId: EntityId, payload: ByteArray) {
    world.get(entityId, Mana::class)?.let { it.current += ByteBuffer.wrap(payload).int }
  }
}
