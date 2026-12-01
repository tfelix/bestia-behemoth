package net.bestia.zone.faction.temple

import net.bestia.bnet.proto.OperationErrorProto.OpError
import net.bestia.zone.economy.CoinPayments
import net.bestia.zone.economy.shop.FixedPriceCounters
import net.bestia.zone.economy.shop.ShopHours
import net.bestia.zone.economy.shop.ShopOfferSMSG
import net.bestia.zone.economy.shop.ShopQuoteSMSG
import net.bestia.zone.economy.shop.ShopReach
import net.bestia.zone.economy.shop.ShopTradeLine
import net.bestia.zone.ecs.core.World
import net.bestia.zone.entity.GameMetrics.CoinSource
import net.bestia.zone.faction.FactionConfig
import net.bestia.zone.identity.ecs.Account
import net.bestia.zone.identity.ecs.FactionMembership
import net.bestia.zone.identity.ecs.Master
import net.bestia.zone.item.ecs.CarryCapacity
import net.bestia.zone.item.ecs.Inventory
import net.bestia.zone.item.ecs.ItemTemplateRegistry
import net.bestia.zone.item.ecs.ObtainItemIntent
import net.bestia.zone.message.OutMessageProcessor
import net.bestia.zone.movement.ecs.Position
import net.bestia.zone.script.EntityScript
import net.bestia.zone.util.EntityId
import org.springframework.stereotype.Component

/**
 * A temple's Quartermaster sells its Order's members what the Order's skills use, at fixed prices, through the shop
 * window of the towns. Its coins go to the world reserve. Tick thread only.
 */
@Component
class QuartermasterScript(
  private val temples: TempleRegistry,
  private val items: ItemTemplateRegistry,
  private val coins: CoinPayments,
  private val out: OutMessageProcessor,
  private val config: FactionConfig,
) : EntityScript, FixedPriceCounters {

  override fun onInteract(world: World, actorId: EntityId, entityId: EntityId): OpError? {
    return open(world, actorId, entityId)
  }

  override fun keeps(world: World, merchantId: EntityId): Boolean {
    return world.get(merchantId, TempleNpc::class)?.role == TempleNpc.Role.QUARTERMASTER
  }

  override fun open(world: World, viewerId: EntityId, merchantId: EntityId): OpError? {
    refusal(world, viewerId, merchantId)?.let { return it }
    sendWindow(world, viewerId, merchantId)

    return null
  }

  override fun quote(world: World, viewerId: EntityId, merchantId: EntityId, lines: List<ShopTradeLine>) {
    val accountId = world.get(viewerId, Account::class)?.accountId ?: return
    val refusal = refusal(world, viewerId, merchantId)
    if (refusal != null) {
      out.sendToPlayer(accountId, ShopQuoteSMSG(merchantId, emptyList(), 0, refusal))
      return
    }

    val lineCoins = lines.map { coinsFor(it) }
    val unstocked = lineCoins.indexOfFirst { it == null }
    val answer = if (unstocked >= 0) {
      ShopQuoteSMSG(merchantId, emptyList(), 0, OpError.SHOP_NOT_STOCKED, unstocked)
    } else {
      val paid = lineCoins.filterNotNull()
      ShopQuoteSMSG(merchantId, paid, -paid.sum())
    }
    out.sendToPlayer(accountId, answer)
  }

  override fun trade(
    world: World,
    viewerId: EntityId,
    merchantId: EntityId,
    lines: List<ShopTradeLine>,
    expectedBalance: Long,
  ): OpError? {
    refusal(world, viewerId, merchantId)?.let { return it }
    if (!ShopTradeLine.isWellFormed(lines)) {
      return null
    }
    val lineCoins = lines.map { coinsFor(it) ?: return OpError.SHOP_NOT_STOCKED }
    val total = lineCoins.sum()
    if (-total < expectedBalance) {
      sendWindow(world, viewerId, merchantId)
      return OpError.SHOP_PRICE_CHANGED
    }
    if (!canCarry(world, viewerId, lines)) {
      return OpError.SHOP_TOO_HEAVY
    }
    val masterId = world.get(viewerId, Master::class)?.masterId ?: return OpError.REQUEST_REFUSED
    if (!coins.pay(world, viewerId, masterId, total, CoinSource.TEMPLE)) {
      return OpError.SHOP_CANNOT_AFFORD
    }

    val pending = world.get(viewerId, ObtainItemIntent.CreateItemsIntent::class)?.grants.orEmpty()
    val bought = lines.map { ObtainItemIntent.CreateItemIntent(it.itemId, it.amount) }
    world.add(viewerId, ObtainItemIntent.CreateItemsIntent(pending + bought))
    sendWindow(world, viewerId, merchantId)

    return null
  }

  /** Members only, at the counter. A rival is turned away like a townsperson turns away a thief. */
  private fun refusal(world: World, viewerId: EntityId, merchantId: EntityId): OpError? {
    val npc = world.get(merchantId, TempleNpc::class) ?: return OpError.SHOP_NONE_HERE
    val temple = temples.of(npc.siteStructureId) ?: return OpError.SHOP_NONE_HERE
    if (world.get(viewerId, FactionMembership::class)?.faction != temple.faction) {
      return OpError.SHOP_REFUSES_YOU
    }
    val viewerAt = world.get(viewerId, Position::class)?.toVec3L() ?: return OpError.SHOP_NONE_HERE
    val merchantAt = world.get(merchantId, Position::class)?.toVec3L() ?: return OpError.SHOP_NONE_HERE

    return if (ShopReach.withinReach(viewerAt, merchantAt)) null else OpError.SHOP_NONE_HERE
  }

  /** Null for anything the Quartermaster does not sell, and for any selling: it buys nothing. */
  private fun coinsFor(line: ShopTradeLine): Long? {
    if (line.selling) {
      return null
    }

    return pricesByItemId()[line.itemId]?.times(line.amount)
  }

  private fun pricesByItemId(): Map<Long, Long> {
    return config.temples.quartermasterPrices.entries
      .mapNotNull { (identifier, coins) -> items.idOf(identifier)?.let { it to coins } }
      .toMap()
  }

  private fun canCarry(world: World, viewerId: EntityId, lines: List<ShopTradeLine>): Boolean {
    val inventory = world.get(viewerId, Inventory::class) ?: return false
    val capacity = world.get(viewerId, CarryCapacity::class) ?: return true
    val added = lines.sumOf { (items.templateOf(it.itemId)?.weight ?: 0) * it.amount }

    return inventory.totalWeight + added <= capacity.max
  }

  private fun sendWindow(world: World, viewerId: EntityId, merchantId: EntityId) {
    val accountId = world.get(viewerId, Account::class)?.accountId ?: return
    val entries = pricesByItemId().map { (itemId, coins) -> ShopOfferSMSG.Entry(itemId, ShopTradeLine.MAX_UNITS, coins, 0) }

    // No town and no name: the client names the counter itself.
    out.sendToPlayer(accountId, ShopOfferSMSG(NO_SETTLEMENT, merchantId, "", ShopHours.ALWAYS_OPEN, entries))
  }

  private companion object {
    const val NO_SETTLEMENT = -1
  }
}
