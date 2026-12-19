package net.bestia.zone.item.ecs

import net.bestia.zone.ecs.core.WorldView
import net.bestia.zone.item.container.ReservedItem
import net.bestia.zone.item.persistence.ItemContainer
import net.bestia.zone.item.stat.ItemStatCatalog
import net.bestia.zone.util.EntityId
import org.springframework.stereotype.Component
import java.time.Instant

/** The live bag that shows what this container holds. Reads its lazy slots, so call it outside the world scope. */
fun ItemContainer.toLiveInventory(itemStats: ItemStatCatalog, now: Instant = Instant.now()): Inventory {
  return Inventory(
    items = slots.map { slot ->
      Inventory.Item(
        itemId = slot.template.id,
        amount = slot.amount,
        weight = slot.weight,
        uniqueId = slot.uniqueId,
        stackable = slot.isStackable,
        equipped = slot.isEquipped,
        durability = slot.durability,
        maxDurability = slot.maxDurability,
        slots = slot.slots,
        upgradeLevel = slot.itemInstance?.upgradeLevel ?: 0,
        itemLevel = itemStats.itemLevelOf(slot),
        rolledStats = slot.rolledStats,
        essences = slot.essences,
        heldEssence = slot.heldEssence,
        enchantments = slot.enchantments(now),
        provenance = slot.heldProvenance
      )
    }.toMutableList()
  )
}

/**
 * Shows in a live bag what already changed hands in the database. The database moves first, so a crash between
 * the two loses nothing: the next login reads the truth.
 *
 * One bean, so that a later slice can send a patch to the node that simulates the bag's owner.
 */
@Component
class LiveInventoryMirror(
  private val world: WorldView,
  private val distant: DistantBags? = null,
) {

  /** An entity without a live inventory is offline or despawning; it gets [items] with its next login. */
  fun grant(entityId: EntityId, items: List<ReservedItem>) {
    val patch = InventoryPatch(entityId, granted = items)
    if (distant?.carry(patch) == true) return

    world.modify(entityId) { patch.applyTo(this) }
  }

  /**
   * A bag on another node is not asked: the database gave the item up, and that is the truth.
   *
   * @return false when the live inventory of this node does not hold what the database just gave up
   */
  fun take(entityId: EntityId, item: ReservedItem): Boolean {
    val patch = InventoryPatch(entityId, taken = listOf(item))
    if (distant?.carry(patch) == true) return true

    return world.modify(entityId) { patch.applyTo(this) } ?: false
  }
}
