package net.bestia.zone.cards.dealer

import net.bestia.bnet.proto.OperationErrorProto.OpError
import net.bestia.zone.cards.CardsConfig
import net.bestia.zone.economy.shop.FixedPriceCounters
import net.bestia.zone.economy.shop.FixedPriceSales
import net.bestia.zone.economy.shop.FixedPriceStock
import net.bestia.zone.economy.shop.ShopReach
import net.bestia.zone.economy.shop.ShopTradeLine
import net.bestia.zone.ecs.core.World
import net.bestia.zone.entity.GameMetrics.CoinSource
import net.bestia.zone.movement.ecs.Position
import net.bestia.zone.script.EntityScript
import net.bestia.zone.util.EntityId
import org.springframework.stereotype.Component

/**
 * A card dealer sells packs, starter decks and albums to anyone, at fixed prices, through the shop window of the
 * towns. Boosters are limited per week. Its coins go to the world reserve, so it is a coin sink. Tick thread only.
 */
@Component
class CardDealerCounter(
  private val sales: FixedPriceSales,
  private val stocks: CardDealerStocks,
  private val config: CardsConfig,
) : EntityScript, FixedPriceCounters {

  override fun onInteract(world: World, actorId: EntityId, entityId: EntityId): OpError? {
    return open(world, actorId, entityId)
  }

  override fun keeps(world: World, merchantId: EntityId): Boolean {
    return world.has(merchantId, CardDealer::class)
  }

  override fun open(world: World, viewerId: EntityId, merchantId: EntityId): OpError? {
    refusal(world, viewerId, merchantId)?.let { return it }
    sales.sendWindow(world, viewerId, merchantId, prices(), stockOf(world, merchantId))

    return null
  }

  override fun quote(world: World, viewerId: EntityId, merchantId: EntityId, lines: List<ShopTradeLine>) {
    val refusal = refusal(world, viewerId, merchantId)
    if (refusal != null) {
      sales.refuseQuote(world, viewerId, merchantId, refusal)
      return
    }

    sales.quote(world, viewerId, merchantId, lines, prices())
  }

  override fun trade(
    world: World,
    viewerId: EntityId,
    merchantId: EntityId,
    lines: List<ShopTradeLine>,
    expectedBalance: Long,
  ): OpError? {
    refusal(world, viewerId, merchantId)?.let { return it }

    return sales.trade(
      world, viewerId, merchantId, lines, expectedBalance, prices(), CoinSource.CARD_DEALER, stockOf(world, merchantId)
    )
  }

  private fun refusal(world: World, viewerId: EntityId, merchantId: EntityId): OpError? {
    if (!world.has(merchantId, CardDealer::class)) return OpError.SHOP_NONE_HERE
    val viewerAt = world.get(viewerId, Position::class)?.toVec3L() ?: return OpError.SHOP_NONE_HERE
    val merchantAt = world.get(merchantId, Position::class)?.toVec3L() ?: return OpError.SHOP_NONE_HERE

    return if (ShopReach.withinReach(viewerAt, merchantAt)) null else OpError.SHOP_NONE_HERE
  }

  private fun stockOf(world: World, merchantId: EntityId): FixedPriceStock? {
    val dealer = world.get(merchantId, CardDealer::class) ?: return null

    return stocks.of(dealer.settlementIndex)
  }

  private fun prices(): Map<Long, Long> {
    return sales.pricesOf(config.dealer.prices)
  }
}
