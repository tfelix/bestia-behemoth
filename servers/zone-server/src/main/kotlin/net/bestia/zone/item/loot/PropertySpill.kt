package net.bestia.zone.item.loot

import net.bestia.zone.ecs.core.WorldView
import net.bestia.zone.geometry.Vec3L
import net.bestia.zone.item.ItemProvenance
import net.bestia.zone.item.ecs.Inventory
import net.bestia.zone.item.ecs.SpilledProperty
import net.bestia.zone.item.stat.ItemStatCatalog
import net.bestia.zone.persistence.AsyncJobExecutor
import net.bestia.zone.util.AccountId
import org.springframework.stereotype.Component

/**
 * Drops goods out of a master's keeping, a chest or a station, as their [SpilledProperty]. Posted: the piles land
 * a tick or two later, once the owner's level is read off the tick, because the tick may not query the database
 * and the owner may be offline.
 */
@Component
class PropertySpill(
  private val ownerLevel: OwnerLevel,
  private val jobs: AsyncJobExecutor,
  private val worldView: WorldView,
  private val lootItems: LootItemEntitySpawner,
  private val itemStats: ItemStatCatalog,
) {

  /** The owner's Honorable Citizen level. A port, because the honor slice that knows it sits above `item`. */
  fun interface OwnerLevel {
    fun levelOf(ownerMasterId: Long): Int
  }

  /** What lies on the ground: a stack, or one copy of an instance by its [uniqueId]. */
  data class Pile(
    val itemId: Long,
    val amount: Int,
    val uniqueId: Long = 0L,

    /** 0 when the pile has no level of its own; its level is then its item's. */
    val itemLevel: Int = 0,
    val provenance: ItemProvenance? = null,
  ) {
    companion object {
      fun of(item: Inventory.Item): Pile {
        return Pile(item.itemId, item.amount, item.uniqueId, item.itemLevel, item.provenance)
      }
    }
  }

  fun drop(ownerMasterId: Long, ownerAccountId: AccountId?, at: Vec3L, piles: List<Pile>) {
    if (piles.isEmpty()) return

    jobs.submit(ownerMasterId) {
      val level = ownerLevel.levelOf(ownerMasterId)
      worldView.post {
        piles.forEach { pile ->
          val itemLevel = itemLevelOf(pile)
          val lying = lootItems.spawnLootItem(
            this, itemId = pile.itemId, amount = pile.amount, pos = at, uniqueId = pile.uniqueId,
            provenance = pile.provenance, itemLevel = itemLevel,
          )
          add(lying, SpilledProperty(itemLevel, ownerAccountId, level))
        }
      }
    }
  }

  private fun itemLevelOf(pile: Pile): Int {
    return if (pile.itemLevel > 0) pile.itemLevel else itemStats.itemLevelOf(pile.itemId)
  }
}
