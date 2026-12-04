package net.bestia.zone.item.repair

import net.bestia.zone.battle.ecs.status.IsStatusValueDirty
import net.bestia.zone.ecs.core.World
import net.bestia.zone.item.container.InventoryService
import net.bestia.zone.item.ecs.Equipment
import net.bestia.zone.item.ecs.Inventory
import net.bestia.zone.item.ecs.ItemOwner
import net.bestia.zone.item.ecs.ItemTemplateRegistry
import net.bestia.zone.item.equip.EquipmentSlot
import net.bestia.zone.persistence.AsyncJobExecutor
import net.bestia.zone.util.EntityId
import org.springframework.stereotype.Component

/**
 * Restores the full durability of a held or worn copy, as a forge repair does. Shared by everything that mends
 * gear without the forge: a repair kit and a town smith. Tick thread only.
 */
@Component
class GearMender(
  private val templates: ItemTemplateRegistry,
  private val inventoryService: InventoryService,
  private val asyncJobExecutor: AsyncJobExecutor,
) {

  /** The rules of a forge repair: a single copy that wears and has worn. */
  fun needsMending(world: World, holderId: EntityId, item: Inventory.Item): Boolean {
    val template = templates.templateOf(item.itemId) ?: return false
    val isCopy = item.uniqueId != 0L && !template.stackable

    return isCopy && item.maxDurability > 0 && durabilityOf(world, holderId, item) < item.maxDurability
  }

  /** Every held or worn copy of [holderId] that [needsMending], worn gear first. */
  fun wornOut(world: World, holderId: EntityId): List<Inventory.Item> {
    val inventory = world.get(holderId, Inventory::class) ?: return emptyList()

    return inventory.getItems()
      .filter { needsMending(world, holderId, it) }
      .sortedByDescending { it.equipped }
  }

  fun mend(world: World, holderId: EntityId, item: Inventory.Item) {
    val inventory = world.get(holderId, Inventory::class) ?: return
    val owner = ItemOwner.of(world, holderId) ?: return
    val worn = wornCopyOf(world, holderId, item)

    inventory.mirrorWear(item.uniqueId, item.maxDurability, item.maxDurability)
    if (worn != null) {
      worn.equipment.replace(worn.slot, worn.item.copy(durability = worn.item.maxDurability))
      world.add(holderId, IsStatusValueDirty)
    }
    asyncJobExecutor.submit(owner.masterId) {
      inventoryService.repair(owner.masterId, item.uniqueId, owner.playerBestiaId)
    }
  }

  /** A worn copy's wear lives on the slot; the bag's mirror of it is only brought up to date on taking it off. */
  private fun durabilityOf(world: World, holderId: EntityId, item: Inventory.Item): Int {
    return wornCopyOf(world, holderId, item)?.item?.durability ?: item.durability
  }

  private fun wornCopyOf(world: World, wearerId: EntityId, item: Inventory.Item): WornCopy? {
    if (!item.equipped) return null
    val equipment = world.get(wearerId, Equipment::class) ?: return null
    val (slot, worn) = equipment.getWorn().entries.firstOrNull { it.value.uniqueId == item.uniqueId } ?: return null

    return WornCopy(equipment, slot, worn)
  }

  private class WornCopy(val equipment: Equipment, val slot: EquipmentSlot, val item: Equipment.EquippedItem)
}
