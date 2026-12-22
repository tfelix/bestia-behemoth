package net.bestia.zone.gamelog

import net.bestia.zone.item.ItemProvenance
import net.bestia.zone.item.container.InventoryService

/** Stands in for a feature that calls the inventory from its own package, through a lambda as most do. */
class OutsideCaller(private val inventoryService: InventoryService) {

  fun give(masterId: Long, itemId: Long, provenance: ItemProvenance) {
    listOf(itemId).forEach { id ->
      val job = Runnable { inventoryService.grantToMaster(masterId, id, 1, provenance = provenance) }
      job.run()
    }
  }
}
