package net.bestia.zone.honor

import net.bestia.zone.geometry.Vec3L
import net.bestia.zone.item.ItemProvenance
import net.bestia.zone.item.ecs.Inventory
import net.bestia.zone.item.ecs.SpilledProperty
import net.bestia.zone.item.loot.LootItemEntitySpawner
import net.bestia.zone.item.stat.ItemStatCatalog
import net.bestia.zone.util.AccountId
import org.springframework.stereotype.Component

/**
 * Drops goods out of a master's keeping, a chest or a station, as their [SpilledProperty]. Posted: the piles land
 * a tick or two later, once [HonorableCitizen] has read the owner's level off the tick.
 */
@Component
class PropertySpill(
  private val honorableCitizen: HonorableCitizen,
  private val lootItems: LootItemEntitySpawner,
  private val itemStats: ItemStatCatalog,
) {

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

    honorableCitizen.spillOnTick(ownerMasterId) { ownerLevel ->
      piles.forEach { pile ->
        val lying = lootItems.spawnLootItem(
          this, itemId = pile.itemId, amount = pile.amount, pos = at, uniqueId = pile.uniqueId,
          provenance = pile.provenance,
        )
        add(lying, SpilledProperty(itemLevelOf(pile), ownerAccountId, ownerLevel))
      }
    }
  }

  private fun itemLevelOf(pile: Pile): Int {
    return if (pile.itemLevel > 0) pile.itemLevel else itemStats.itemLevelOf(pile.itemId)
  }
}
