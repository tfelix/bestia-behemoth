package net.bestia.zone.item.ecs

import net.bestia.zone.item.container.InventoryService
import net.bestia.zone.item.persistence.LootItemEntityPersister
import net.bestia.zone.item.persistence.LootSnapshot
import net.bestia.zone.util.PlayerBestiaId
import org.springframework.stereotype.Component
import org.springframework.transaction.annotation.Transactional

/**
 * Saves a drop in one transaction: the item out of its owner's bag, and the row of what then lies on the ground.
 * Saved apart, a crash between the two would lose the item. The way back is [PickupSave].
 */
@Component
class DropSave(
  private val inventoryService: InventoryService,
  private val groundItems: LootItemEntityPersister,
) {

  /** @return false when the owner does not hold it; nothing is saved then */
  @Transactional
  fun save(masterId: Long, playerBestiaId: PlayerBestiaId?, dropped: LootSnapshot): Boolean {
    inventoryService.removeNamedFromOwner(
      masterId, playerBestiaId, dropped.itemId, dropped.amount, dropped.uniqueId, dropped.provenance
    ) ?: return false
    groundItems.persist(listOf(dropped))

    return true
  }
}
