package net.bestia.zone.economy

import net.bestia.zone.item.ecs.BagTakes
import io.github.oshai.kotlinlogging.KotlinLogging
import net.bestia.zone.ecs.core.World
import net.bestia.zone.ecs.core.WorldView
import net.bestia.zone.entity.GameMetrics.CoinSource
import net.bestia.zone.item.container.InventoryService
import net.bestia.zone.item.ecs.Inventory
import net.bestia.zone.item.ecs.ObtainItemIntent
import net.bestia.zone.item.ecs.grantItems
import net.bestia.zone.persistence.AsyncJobExecutor
import net.bestia.zone.persistence.retryingTransientFailures
import net.bestia.zone.util.EntityId
import org.springframework.stereotype.Component

/** Coins a service takes from a player's bag, which go back to the world reserve. Tick thread only. */
@Component
class CoinPayments(
  private val inventoryService: InventoryService,
  private val commodities: CommodityItems,
  private val reserve: WorldReserve,
  private val world: WorldView,
  private val asyncJobExecutor: AsyncJobExecutor,
) {

  fun heldBy(world: World, entityId: EntityId): Long {
    val coin = commodities.coinItemId() ?: return 0
    val inventory = world.get(entityId, Inventory::class) ?: return 0

    return inventory.getItems().filter { it.itemId == coin && it.isStackable }.sumOf { it.amount.toLong() }
  }

  /**
   * Takes [coins] off the live bag now and out of the database in a job, as a shop trade does. They go back to
   * the world reserve once the database agrees.
   *
   * @return false when the bag does not hold them
   */
  fun pay(world: World, entityId: EntityId, masterId: Long, coins: Long, source: CoinSource): Boolean {
    return payTo(world, entityId, masterId, coins, source) { reserve.charge(-coins.toDouble(), source) }
  }

  /**
   * Like [pay], but [receive] takes the coins in on the tick once the database agrees, for a purse other than the
   * reserve.
   */
  fun payTo(world: World, entityId: EntityId, masterId: Long, coins: Long, source: CoinSource, receive: () -> Unit): Boolean {
    if (coins == 0L) return true

    val coin = commodities.coinItemId() ?: return false
    val amount = coins.toInt()
    BagTakes.take(world, entityId, coin, amount) ?: return false

    asyncJobExecutor.submit(masterId) {
      if (takeDurably(masterId, coin, amount)) {
        this.world.read { receive() }
      } else {
        // The live bag is put right by the next login; what was paid for already happened, so it came free.
        LOG.warn { "Master $masterId paid $coins coins to $source, but the database still holds them" }
      }
    }

    return true
  }

  /**
   * Like [pay], but for [goods] that are saved as well: they are handed over once the database took the coins, and
   * the coins go back into the live bag when it did not.
   */
  fun buy(
    world: World,
    entityId: EntityId,
    masterId: Long,
    coins: Long,
    source: CoinSource,
    goods: List<ObtainItemIntent.CreateItemIntent>,
  ): Boolean {
    val coin = commodities.coinItemId() ?: return false
    val amount = coins.toInt()
    val taken = BagTakes.take(world, entityId, coin, amount) ?: return false

    asyncJobExecutor.submit(masterId) {
      if (takeDurably(masterId, coin, amount)) {
        handOver(entityId, masterId, goods)
        this.world.read { reserve.charge(-coins.toDouble(), source) }
      } else {
        LOG.warn { "Master $masterId could not pay $coins coins to $source and gets them back" }
        this.world.modify(entityId) { id -> get(id, Inventory::class)?.addItems(taken) }
      }
    }

    return true
  }

  private fun handOver(entityId: EntityId, masterId: Long, goods: List<ObtainItemIntent.CreateItemIntent>) {
    val isQueued = world.modify(entityId) { id -> grantItems(id, goods) } != null
    if (!isQueued) {
      // The buyer left the world in between. The live bag catches up on the next login.
      goods.forEach { inventoryService.grantToMaster(masterId, it.itemId, it.amount) }
    }
  }

  private fun takeDurably(masterId: Long, coin: Long, amount: Int): Boolean {
    return try {
      retryingTransientFailures { inventoryService.consumeAll(masterId, listOf(coin to amount)) }
    } catch (e: Exception) {
      LOG.error(e) { "Taking $amount coins from master $masterId rolled back" }
      false
    }
  }

  private companion object {
    private val LOG = KotlinLogging.logger { }
  }
}
