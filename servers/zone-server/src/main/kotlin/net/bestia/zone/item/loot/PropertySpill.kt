package net.bestia.zone.item.loot

import io.github.oshai.kotlinlogging.KotlinLogging
import net.bestia.zone.ecs.core.WorldView
import net.bestia.zone.geometry.Vec3L
import net.bestia.zone.item.ItemProvenance
import net.bestia.zone.item.ecs.Inventory
import net.bestia.zone.item.ecs.SpilledProperty
import net.bestia.zone.item.stat.ItemStatCatalog
import net.bestia.zone.item.persistence.LootItemEntityPersister
import net.bestia.zone.item.persistence.LootSnapshot
import net.bestia.zone.persistence.AsyncJobExecutor
import net.bestia.zone.persistence.afterCommit
import net.bestia.zone.persistence.retryingTransientFailures
import net.bestia.zone.util.AccountId
import net.bestia.zone.ecs.core.EntityIdGenerator
import org.springframework.stereotype.Component
import org.springframework.transaction.annotation.Propagation
import org.springframework.transaction.annotation.Transactional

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
  private val groundItems: LootItemEntityPersister,
  private val entityIds: EntityIdGenerator,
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

    val lying = piles.map { lyingAt(at, it) }
    jobs.submit(ownerMasterId) {
      val level = ownerLevel.levelOf(ownerMasterId)
      try {
        retryingTransientFailures { groundItems.persist(lying) }
      } catch (e: Exception) {
        LOG.error(e) { "Could not save ${lying.size} spilled pile(s) of master $ownerMasterId; the next sweep does" }
      }
      spawn(lying, ownerAccountId, level)
    }
  }

  /** [drop] for goods that leave their keeping in the caller's transaction: nothing lies there if it rolls back. */
  @Transactional(propagation = Propagation.MANDATORY)
  fun dropWithin(ownerMasterId: Long, ownerAccountId: AccountId?, at: Vec3L, piles: List<Pile>) {
    val lying = piles.map { lyingAt(at, it) }
    val level = ownerLevel.levelOf(ownerMasterId)
    groundItems.persist(lying)
    afterCommit { spawn(lying, ownerAccountId, level) }
  }

  private fun spawn(lying: List<LootSnapshot>, ownerAccountId: AccountId?, ownerLevel: Int) {
    worldView.post {
      lying.forEach { pile ->
        add(lootItems.spawnSaved(this, pile), SpilledProperty(pile.itemLevel ?: 0, ownerAccountId, ownerLevel))
      }
    }
  }

  private fun lyingAt(at: Vec3L, pile: Pile): LootSnapshot {
    return LootSnapshot(
      entityId = entityIds.nextId(),
      itemId = pile.itemId,
      amount = pile.amount,
      uniqueId = pile.uniqueId,
      x = at.x, y = at.y, z = at.z,
      provenance = pile.provenance,
      itemLevel = itemLevelOf(pile),
    )
  }

  private fun itemLevelOf(pile: Pile): Int {
    return if (pile.itemLevel > 0) pile.itemLevel else itemStats.itemLevelOf(pile.itemId)
  }

  private companion object {
    val LOG = KotlinLogging.logger { }
  }
}
