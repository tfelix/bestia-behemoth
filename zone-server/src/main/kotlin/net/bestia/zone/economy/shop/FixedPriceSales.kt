package net.bestia.zone.economy.shop

import net.bestia.bnet.proto.OperationErrorProto.OpError
import net.bestia.zone.economy.CoinPayments
import net.bestia.zone.ecs.core.World
import net.bestia.zone.entity.GameMetrics.CoinSource
import net.bestia.zone.identity.ecs.Account
import net.bestia.zone.identity.ecs.Master
import net.bestia.zone.item.ecs.CarryCapacity
import net.bestia.zone.item.ecs.Inventory
import net.bestia.zone.item.ecs.ItemTemplateRegistry
import net.bestia.zone.item.ecs.ObtainItemIntent
import net.bestia.zone.message.OutMessageProcessor
import net.bestia.zone.util.EntityId
import org.springframework.stereotype.Component

/**
 * Selling at a [FixedPriceCounters] counter: a price list by item id, paid into the world reserve, nothing bought back.
 * The counter decides who may buy; this does the quoting, the paying and the handing over. Tick thread only.
 */
@Component
class FixedPriceSales(
  private val items: ItemTemplateRegistry,
  private val coins: CoinPayments,
  private val out: OutMessageProcessor,
) {

  /** The counter's prices, by item identifier, as item ids; an identifier no item has is left out. */
  fun pricesOf(byIdentifier: Map<String, Long>): Map<Long, Long> {
    return byIdentifier.entries.mapNotNull { (identifier, coins) -> items.idOf(identifier)?.let { it to coins } }.toMap()
  }

  fun quote(world: World, viewerId: EntityId, merchantId: EntityId, lines: List<ShopTradeLine>, prices: Map<Long, Long>) {
    val accountId = world.get(viewerId, Account::class)?.accountId ?: return

    val lineCoins = lines.map { coinsFor(it, prices) }
    val unstocked = lineCoins.indexOfFirst { it == null }
    val answer = if (unstocked >= 0) {
      ShopQuoteSMSG(merchantId, emptyList(), 0, OpError.SHOP_NOT_STOCKED, unstocked)
    } else {
      val paid = lineCoins.filterNotNull()
      ShopQuoteSMSG(merchantId, paid, -paid.sum())
    }
    out.sendToPlayer(accountId, answer)
  }

  fun refuseQuote(world: World, viewerId: EntityId, merchantId: EntityId, refusal: OpError) {
    val accountId = world.get(viewerId, Account::class)?.accountId ?: return
    out.sendToPlayer(accountId, ShopQuoteSMSG(merchantId, emptyList(), 0, refusal))
  }

  /** Pays and hands the goods over at once, then sends the window again. @return why it could not */
  fun trade(
    world: World,
    viewerId: EntityId,
    merchantId: EntityId,
    lines: List<ShopTradeLine>,
    expectedBalance: Long,
    prices: Map<Long, Long>,
    source: CoinSource,
    stock: FixedPriceStock? = null,
  ): OpError? {
    if (!ShopTradeLine.isWellFormed(lines)) {
      return null
    }
    val lineCoins = lines.map { coinsFor(it, prices) ?: return OpError.SHOP_NOT_STOCKED }
    val total = lineCoins.sum()
    if (-total < expectedBalance) {
      sendWindow(world, viewerId, merchantId, prices, stock)
      return OpError.SHOP_PRICE_CHANGED
    }
    if (stock != null && !inStock(lines, stock)) {
      return OpError.SHOP_OUT_OF_STOCK
    }
    if (!canCarry(world, viewerId, lines)) {
      return OpError.SHOP_TOO_HEAVY
    }
    val masterId = world.get(viewerId, Master::class)?.masterId ?: return OpError.REQUEST_REFUSED
    if (!coins.pay(world, viewerId, masterId, total, source)) {
      return OpError.SHOP_CANNOT_AFFORD
    }

    val pending = world.get(viewerId, ObtainItemIntent.CreateItemsIntent::class)?.grants.orEmpty()
    val bought = lines.map { ObtainItemIntent.CreateItemIntent(it.itemId, it.amount) }
    world.add(viewerId, ObtainItemIntent.CreateItemsIntent(pending + bought))
    lines.forEach { stock?.sold(it.itemId, it.amount) }
    sendWindow(world, viewerId, merchantId, prices, stock)

    return null
  }

  /** No town and no name: the client names the counter itself. */
  fun sendWindow(
    world: World,
    viewerId: EntityId,
    merchantId: EntityId,
    prices: Map<Long, Long>,
    stock: FixedPriceStock? = null,
  ) {
    val accountId = world.get(viewerId, Account::class)?.accountId ?: return
    val entries = prices.map { (itemId, coins) ->
      val offered = stock?.left(itemId) ?: ShopTradeLine.MAX_UNITS
      ShopOfferSMSG.Entry(itemId, offered, coins, 0)
    }

    out.sendToPlayer(accountId, ShopOfferSMSG(NO_SETTLEMENT, merchantId, "", ShopHours.ALWAYS_OPEN, entries))
  }

  /** Null for anything the counter does not sell, and for any selling: it buys nothing. */
  private fun coinsFor(line: ShopTradeLine, prices: Map<Long, Long>): Long? {
    if (line.selling) {
      return null
    }

    return prices[line.itemId]?.times(line.amount)
  }

  private fun inStock(lines: List<ShopTradeLine>, stock: FixedPriceStock): Boolean {
    val wanted = lines.groupBy { it.itemId }.mapValues { (_, same) -> same.sumOf { it.amount } }

    return wanted.all { (itemId, amount) -> amount <= (stock.left(itemId) ?: Int.MAX_VALUE) }
  }

  private fun canCarry(world: World, viewerId: EntityId, lines: List<ShopTradeLine>): Boolean {
    val inventory = world.get(viewerId, Inventory::class) ?: return false
    val capacity = world.get(viewerId, CarryCapacity::class) ?: return true
    val added = lines.sumOf { (items.templateOf(it.itemId)?.weight ?: 0) * it.amount }

    return inventory.totalWeight + added <= capacity.max
  }

  private companion object {
    const val NO_SETTLEMENT = -1
  }
}
