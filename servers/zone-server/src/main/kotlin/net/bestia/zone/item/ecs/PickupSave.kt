package net.bestia.zone.item.ecs

import net.bestia.zone.item.ItemProvenance
import net.bestia.zone.item.container.InventoryService
import net.bestia.zone.item.persistence.ItemInstance
import net.bestia.zone.item.stat.ItemRoll
import net.bestia.zone.persistence.PersistedEntityRepository
import net.bestia.zone.persistence.deleteAllByEntityIdIn
import net.bestia.zone.util.EntityId
import net.bestia.zone.util.PlayerBestiaId
import org.springframework.stereotype.Component
import org.springframework.transaction.annotation.Transactional

/**
 * Saves a pickup in one transaction: the item into its owner's bag, and the row of the stack it came from out of
 * the ground. Saved apart, a crash between the two would load the stack again beside the item in the bag.
 */
@Component
class PickupSave(
  private val inventoryService: InventoryService,
  private val groundRows: PersistedEntityRepository,
) {

  /** @return as [InventoryService.grantToOwner] */
  @Transactional
  fun save(
    stackId: EntityId,
    masterId: Long,
    playerBestiaId: PlayerBestiaId?,
    itemId: Long,
    amount: Int,
    uniqueId: Long,
    roll: ItemRoll?,
    provenance: ItemProvenance?,
    freshInstanceIds: List<Long>,
  ): ItemInstance? {
    val reattached = inventoryService.grantToOwner(
      masterId, playerBestiaId, itemId, amount, uniqueId, roll, provenance, freshInstanceIds
    )
    groundRows.deleteAllByEntityIdIn(listOf(stackId))

    return reattached
  }
}
