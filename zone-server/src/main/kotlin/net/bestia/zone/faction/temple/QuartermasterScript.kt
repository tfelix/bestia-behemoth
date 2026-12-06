package net.bestia.zone.faction.temple

import net.bestia.bnet.proto.OperationErrorProto.OpError
import net.bestia.zone.economy.shop.FixedPriceCounters
import net.bestia.zone.economy.shop.FixedPriceSales
import net.bestia.zone.economy.shop.ShopReach
import net.bestia.zone.economy.shop.ShopTradeLine
import net.bestia.zone.ecs.core.World
import net.bestia.zone.entity.GameMetrics.CoinSource
import net.bestia.zone.faction.FactionConfig
import net.bestia.zone.identity.ecs.FactionMembership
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
  private val sales: FixedPriceSales,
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

    return sales.trade(world, viewerId, merchantId, lines, expectedBalance, prices(), CoinSource.TEMPLE)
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

  private fun prices(): Map<Long, Long> {
    return sales.pricesOf(config.temples.quartermasterPrices)
  }
}
