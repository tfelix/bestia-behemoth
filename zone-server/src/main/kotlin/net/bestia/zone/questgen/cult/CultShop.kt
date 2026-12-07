package net.bestia.zone.questgen.cult

import net.bestia.bnet.proto.OperationErrorProto.OpError
import net.bestia.zone.economy.shop.FixedPriceCounters
import net.bestia.zone.economy.shop.FixedPriceSales
import net.bestia.zone.economy.shop.ShopReach
import net.bestia.zone.economy.shop.ShopTradeLine
import net.bestia.zone.ecs.core.World
import net.bestia.zone.entity.GameMetrics.CoinSource
import net.bestia.zone.fact.ecs.KnownFacts
import net.bestia.zone.honor.HonorAct
import net.bestia.zone.honor.HonorService
import net.bestia.zone.movement.ecs.Position
import net.bestia.zone.questgen.QuestgenConfig
import net.bestia.zone.util.EntityId
import org.springframework.stereotype.Component
import java.util.concurrent.ConcurrentHashMap

/**
 * Once a master sheltered a hunted cult, its faithful sell to every master who knows its sign. Dealing with them is
 * frowned on: a town that sees it thinks less of the master. Tick thread.
 */
@Component
class CultShop(
  private val fates: CultFates,
  private val sales: FixedPriceSales,
  private val honor: HonorService,
  private val config: QuestgenConfig,
) : FixedPriceCounters {

  /** Faithful -> cult, for every faithful a master has asked to trade with: how a shop message finds its way here. */
  private val counters = ConcurrentHashMap<EntityId, Int>()

  fun isOpen(cult: Int): Boolean {
    return fates.of(cult) == CultFates.Fate.SHELTERED
  }

  /** Opens [faithfulId]'s counter to [viewerId]. @return why it could not */
  fun openFor(world: World, viewerId: EntityId, faithfulId: EntityId, cult: Int): OpError? {
    counters[faithfulId] = cult

    return open(world, viewerId, faithfulId)
  }

  override fun keeps(world: World, merchantId: EntityId): Boolean {
    return counters.containsKey(merchantId)
  }

  override fun open(world: World, viewerId: EntityId, merchantId: EntityId): OpError? {
    refusal(world, viewerId, merchantId)?.let { return it }
    sales.sendWindow(world, viewerId, merchantId, prices())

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

    val failed = sales.trade(world, viewerId, merchantId, lines, expectedBalance, prices(), CoinSource.CULT)
    if (failed == null) {
      world.get(viewerId, Position::class)?.toVec3L()?.let { honor.record(world, HonorAct.TRADE_WITH_CULT, viewerId, it) }
    }

    return failed
  }

  private fun refusal(world: World, viewerId: EntityId, merchantId: EntityId): OpError? {
    val cult = counters[merchantId] ?: return OpError.SHOP_NONE_HERE
    if (!isOpen(cult)) return OpError.SHOP_CLOSED
    if (world.get(viewerId, KnownFacts::class)?.knows(CultSigns.signOf(cult)) != true) return OpError.SHOP_NONE_HERE
    val viewerAt = world.get(viewerId, Position::class)?.toVec3L() ?: return OpError.SHOP_NONE_HERE
    val merchantAt = world.get(merchantId, Position::class)?.toVec3L() ?: return OpError.SHOP_NONE_HERE

    return if (ShopReach.withinReach(viewerAt, merchantAt)) null else OpError.SHOP_NONE_HERE
  }

  private fun prices(): Map<Long, Long> {
    return sales.pricesOf(config.cultShopStock)
  }
}
