package net.bestia.zone.battle.ecs.exp

import net.bestia.zone.cluster.ghost.OwedToOwner
import net.bestia.zone.ecs.core.Ghost
import net.bestia.zone.ecs.core.World
import net.bestia.zone.ecs.core.update
import net.bestia.zone.util.EntityId
import org.springframework.stereotype.Component
import java.nio.ByteBuffer

/**
 * Experience that this node granted to an entity of another node, for a kill here or for work here. That
 * node adds it, so the level, its points and its saving stay in one place.
 */
@Component
class OwedExp : OwedToOwner {

  override val kind = 1

  override fun take(world: World, owed: (ghostId: EntityId, ownerNodeId: Int, payload: ByteArray) -> Unit) {
    val gained = ArrayList<Triple<EntityId, Int, Int>>()
    world.query(Ghost::class, GainExp::class).each { id -> gained += Triple(id, get<Ghost>().ownerNodeId, get<GainExp>().value) }

    for ((id, ownerNodeId, value) in gained) {
      world.remove(id, GainExp::class)
      if (value > 0) owed(id, ownerNodeId, ByteBuffer.allocate(Int.SIZE_BYTES).putInt(value).array())
    }
  }

  override fun give(world: World, entityId: EntityId, payload: ByteArray) {
    val value = ByteBuffer.wrap(payload).int

    world.update(entityId, { GainExp() }) { it.value += value }
  }
}
