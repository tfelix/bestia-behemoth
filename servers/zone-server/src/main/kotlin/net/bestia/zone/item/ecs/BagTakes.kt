package net.bestia.zone.item.ecs

import net.bestia.zone.cluster.ghost.OwedToOwner
import net.bestia.zone.ecs.core.World
import net.bestia.zone.util.EntityId
import org.springframework.stereotype.Component
import java.nio.ByteBuffer

/**
 * Takes plain units out of a live bag, also out of the bag of a master that another node simulates while its
 * player drives a bestia here. The copy here is taken from at once, so the next check on this node sees it.
 */
@Component
class BagTakes : OwedToOwner {

  override val kind = 10

  override fun take(world: World, owed: (ghostId: EntityId, ownerNodeId: Int, payload: ByteArray) -> Unit) {
    world.takeOwed(BagTakeDue::class).forEach {
      val payload = ByteBuffer.allocate(Long.SIZE_BYTES + Int.SIZE_BYTES).putLong(it.due.itemId).putInt(it.due.amount).array()
      owed(it.entityId, it.ownerNodeId, payload)
    }
  }

  override fun give(world: World, entityId: EntityId, payload: ByteArray) {
    val buffer = ByteBuffer.wrap(payload)

    // A bag that does not hold them is put right by the next login: the database is the truth.
    world.get(entityId, Inventory::class)?.takeAcrossPiles(buffer.long, buffer.int)
  }

  companion object {

    /** @return what left the bag of this node, one entry per pile, or null when it does not hold [amount] */
    fun take(world: World, entityId: EntityId, itemId: Long, amount: Int): List<Inventory.Item>? {
      val taken = world.get(entityId, Inventory::class)?.takeAcrossPiles(itemId, amount) ?: return null
      if (world.isGhost(entityId)) world.oweToOwner(entityId, BagTakeDue(itemId, amount))

      return taken
    }
  }
}
