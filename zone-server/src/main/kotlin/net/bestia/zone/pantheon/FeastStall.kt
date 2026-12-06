package net.bestia.zone.pantheon

import net.bestia.bnet.proto.OperationErrorProto.OpError
import net.bestia.zone.economy.shop.FixedPriceCounters
import net.bestia.zone.economy.shop.FixedPriceSales
import net.bestia.zone.economy.shop.ShopReach
import net.bestia.zone.economy.shop.ShopTradeLine
import net.bestia.zone.ecs.core.World
import net.bestia.zone.entity.GameMetrics.CoinSource
import net.bestia.zone.movement.ecs.Position
import net.bestia.zone.util.EntityId
import net.bestia.zone.world.time.BestiaClock
import org.springframework.stereotype.Component
import java.util.concurrent.ConcurrentHashMap

/** Through its god's feast, a town priest sells the god's charm and the feast pie. */
@Component
class FeastStall(
  private val calendar: FeastCalendar,
  private val patrons: TownPatrons,
  private val sales: FixedPriceSales,
  private val clock: BestiaClock,
) : FixedPriceCounters {

  /** Priest -> town, for every priest a master has asked to see the stall: how a shop message finds its way here. */
  private val stalls = ConcurrentHashMap<EntityId, Int>()

  fun isOpen(settlement: Int): Boolean {
    return calendar.feastOn(settlement, clock.now().absoluteDay.toLong())?.kind == FeastKind.PATRON
  }

  /** Opens [priestId]'s stall to [viewerId]. @return why it could not */
  fun openFor(world: World, viewerId: EntityId, priestId: EntityId, settlement: Int): OpError? {
    stalls[priestId] = settlement

    return open(world, viewerId, priestId)
  }

  override fun keeps(world: World, merchantId: EntityId): Boolean {
    return stalls.containsKey(merchantId)
  }

  override fun open(world: World, viewerId: EntityId, merchantId: EntityId): OpError? {
    refusal(world, viewerId, merchantId)?.let { return it }
    sales.sendWindow(world, viewerId, merchantId, prices(merchantId))

    return null
  }

  override fun quote(world: World, viewerId: EntityId, merchantId: EntityId, lines: List<ShopTradeLine>) {
    val refusal = refusal(world, viewerId, merchantId)
    if (refusal != null) {
      sales.refuseQuote(world, viewerId, merchantId, refusal)
      return
    }

    sales.quote(world, viewerId, merchantId, lines, prices(merchantId))
  }

  override fun trade(
    world: World,
    viewerId: EntityId,
    merchantId: EntityId,
    lines: List<ShopTradeLine>,
    expectedBalance: Long,
  ): OpError? {
    refusal(world, viewerId, merchantId)?.let { return it }

    return sales.trade(world, viewerId, merchantId, lines, expectedBalance, prices(merchantId), CoinSource.FEAST)
  }

  private fun refusal(world: World, viewerId: EntityId, merchantId: EntityId): OpError? {
    val settlement = stalls[merchantId] ?: return OpError.SHOP_NONE_HERE
    if (!isOpen(settlement)) return OpError.SHOP_CLOSED
    val viewerAt = world.get(viewerId, Position::class)?.toVec3L() ?: return OpError.SHOP_NONE_HERE
    val merchantAt = world.get(merchantId, Position::class)?.toVec3L() ?: return OpError.SHOP_NONE_HERE

    return if (ShopReach.withinReach(viewerAt, merchantAt)) null else OpError.SHOP_NONE_HERE
  }

  private fun prices(merchantId: EntityId): Map<Long, Long> {
    val patron = stalls[merchantId]?.let(patrons::of) ?: return emptyMap()
    val charm = DomainCustoms.of(patron.domain).blessing.charm

    return sales.pricesOf(mapOf(charm to CHARM_COINS, FEAST_PIE to PIE_COINS))
  }

  companion object {
    private const val FEAST_PIE = "feast_pie"
    private const val CHARM_COINS = 800L
    private const val PIE_COINS = 80L

    /** Item identifiers sold at a feast stall and nowhere else: nobody crafts or cooks them. */
    val GOODS: Set<String> = BlessingTheme.entries.map { it.charm }.toSet() + FEAST_PIE
  }
}
