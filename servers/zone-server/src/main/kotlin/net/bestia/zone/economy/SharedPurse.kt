package net.bestia.zone.economy

import net.bestia.zone.ecs.core.WorldView
import net.bestia.zone.identity.MasterEntityResolver
import net.bestia.zone.item.container.InventoryService
import net.bestia.zone.item.container.ItemHolder
import net.bestia.zone.item.container.ReservedItem
import net.bestia.zone.item.ecs.LiveInventoryMirror
import net.bestia.zone.persistence.afterCommit
import net.bestia.zone.util.EntityId
import net.bestia.zone.util.PlayerBestiaId
import org.springframework.stereotype.Component

/**
 * The coins a bestia working for its master spends: its own bag first, the master's after it, as a shared purse.
 * Without a bestia it is the master's bag alone. Inside the caller's transaction; the live bags follow after the
 * commit.
 */
@Component
class SharedPurse(
  private val inventoryService: InventoryService,
  private val commodityItems: CommodityItems,
  private val masters: MasterEntityResolver,
  private val world: WorldView,
  private val liveBags: LiveInventoryMirror = LiveInventoryMirror(world),
) {

  /** Who spends or earns: a master, or one of its bestias with [bestiaEntityId] the bestia in the world, if any. */
  data class Owner(val masterId: Long, val playerBestiaId: PlayerBestiaId? = null, val bestiaEntityId: EntityId? = null)

  /** @return false, with nothing taken, when both bags together hold fewer than [coins] */
  fun take(owner: Owner, coins: Long): Boolean {
    if (coins <= 0) return true
    val coinId = commodityItems.coinItemId() ?: return false

    val fromBestia = owner.playerBestiaId
      ?.let { minOf(coins, inventoryService.freeAmount(owner.masterId, it, coinId).toLong()) } ?: 0L
    val fromMaster = coins - fromBestia
    val shares = buildMap<ItemHolder, Map<Long, Int>> {
      if (fromBestia > 0) put(ItemHolder.Bestia(owner.playerBestiaId!!), mapOf(coinId to fromBestia.toInt()))
      if (fromMaster > 0) put(ItemHolder.Master, mapOf(coinId to fromMaster.toInt()))
    }
    if (!inventoryService.consumeAllFrom(owner.masterId, shares)) return false

    afterCommit {
      if (fromBestia > 0) owner.bestiaEntityId?.let { takeFromLive(it, coinId, fromBestia) }
      if (fromMaster > 0) masters.playedMasterEntityOf(owner.masterId)?.let { takeFromLive(it, coinId, fromMaster) }
    }

    return true
  }

  /** Pays [coins] into the bag of whoever earned them: the bestia's own, or the master's. */
  fun pay(owner: Owner, coins: Long) {
    if (coins <= 0) return
    val coinId = commodityItems.coinItemId() ?: return

    inventoryService.grantToOwner(owner.masterId, owner.playerBestiaId, coinId, coins.toInt())
    afterCommit {
      val live = if (owner.playerBestiaId != null) owner.bestiaEntityId else masters.playedMasterEntityOf(owner.masterId)
      live?.let { liveBags.grant(it, listOf(ReservedItem.stack(coinId, coins.toInt(), weight = 0))) }
    }
  }

  private fun takeFromLive(entityId: EntityId, coinId: Long, coins: Long) {
    liveBags.take(entityId, ReservedItem.stack(coinId, coins.toInt(), weight = 0))
  }
}
