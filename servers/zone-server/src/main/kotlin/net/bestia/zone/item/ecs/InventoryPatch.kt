package net.bestia.zone.item.ecs

import net.bestia.zone.ecs.core.World
import net.bestia.zone.item.container.ReservedItem
import net.bestia.zone.util.EntityId

/** What a live bag gains and loses after the database moved it. */
data class InventoryPatch(
  val entityId: EntityId,
  val granted: List<ReservedItem> = emptyList(),
  val taken: List<ReservedItem> = emptyList(),
) {

  /** @return false when the entity has no live bag, or the bag does not hold all that is [taken] */
  fun applyTo(world: World): Boolean {
    val inventory = world.get(entityId, Inventory::class) ?: return false
    granted.forEach { inventory.addItem(it.toLiveItem()) }

    return taken.map { takeFrom(inventory, it) }.all { it }
  }

  private fun takeFrom(inventory: Inventory, item: ReservedItem): Boolean {
    val held = when {
      item.uniqueId != 0L -> inventory.byPlayerItemId(item.uniqueId)
      else -> inventory.getItems().firstOrNull {
        it.itemId == item.itemId && it.isStackable && it.provenance == item.provenance
      }
    }

    return held != null && inventory.take(held.playerItemId, item.amount)
  }
}
