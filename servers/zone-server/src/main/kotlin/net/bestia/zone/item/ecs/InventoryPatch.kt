package net.bestia.zone.item.ecs

import net.bestia.zone.battle.ecs.status.IsStatusValueDirty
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

    taken.forEach { takeOff(world, it) }

    return taken.map { takeFrom(inventory, it) }.all { it }
  }

  /** The player may have put the item on while the database moved it. Gear left in its slot would keep its stats. */
  private fun takeOff(world: World, item: ReservedItem) {
    val equipment = world.get(entityId, Equipment::class) ?: return
    val slot = equipment.slotOf(item.uniqueId) ?: return

    equipment.unequip(slot)
    world.add(entityId, IsStatusValueDirty)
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
