package net.bestia.zone.spawn.ecs

import net.bestia.zone.geometry.Vec3L
import net.bestia.zone.identity.ecs.OwnedBestia
import net.bestia.zone.item.container.InventoryService
import net.bestia.zone.item.keepsake.KeepsakeBags
import net.bestia.zone.item.persistence.ItemContainer
import net.bestia.zone.item.persistence.LootItemEntityPersister
import net.bestia.zone.item.persistence.LootSnapshot
import net.bestia.zone.ecs.core.EntityIdGenerator
import org.springframework.stereotype.Component
import org.springframework.transaction.annotation.Transactional

/**
 * Saves the drop of a fallen bestia's bag in one transaction: the items out of the bag, and the rows of what then
 * lies on the ground. Saved apart, a crash between the two would lose the bag.
 */
@Component
class FallenBagSave(
  private val inventoryService: InventoryService,
  private val keepsakes: KeepsakeBags,
  private val groundItems: LootItemEntityPersister,
  private val entityIds: EntityIdGenerator,
) {

  /** What left the bag, and the pile it became. Under a ward the piles are one [bundle] instead. */
  class Dropped(val removed: List<ItemContainer.DetachedItem>, val piles: List<LootSnapshot>, val bundle: LootSnapshot?)

  @Transactional
  fun save(owner: OwnedBestia, fellAt: Vec3L, warded: Boolean): Dropped {
    val removed = inventoryService.removeAllFreeFromOwner(owner.masterId, owner.playerBestiaId)
    val bundle = if (warded) keepsakes.wrap(removed, owner.masterId, fellAt) else null
    val piles = if (bundle == null) removed.map { lyingAt(fellAt, it) } else emptyList()
    groundItems.persist(piles + listOfNotNull(bundle))

    return Dropped(removed, piles, bundle)
  }

  private fun lyingAt(at: Vec3L, item: ItemContainer.DetachedItem): LootSnapshot {
    return LootSnapshot(
      entityId = entityIds.nextId(),
      itemId = item.template.id,
      amount = item.amount,
      uniqueId = item.instance?.id ?: 0L,
      x = at.x, y = at.y, z = at.z,
      provenance = item.instance?.provenance ?: item.provenance,
      itemLevel = item.instance?.itemLevel,
    )
  }
}
