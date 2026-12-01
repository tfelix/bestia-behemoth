package net.bestia.zone.economy.shop

import net.bestia.bnet.proto.OperationErrorProto.OpError
import net.bestia.zone.ecs.core.World
import net.bestia.zone.util.EntityId

/**
 * Counters that sell at set prices and are no town's market, such as an Order's Quartermaster. They answer the same
 * window, quote and trade messages as a town's counter. A higher slice keeps them. Tick thread only.
 */
interface FixedPriceCounters {

  fun keeps(world: World, merchantId: EntityId): Boolean

  /** Sends the window. @return why it could not */
  fun open(world: World, viewerId: EntityId, merchantId: EntityId): OpError?

  /** Answers with a [ShopQuoteSMSG]. */
  fun quote(world: World, viewerId: EntityId, merchantId: EntityId, lines: List<ShopTradeLine>)

  /** Pays and hands the goods over at once, then sends the window again. @return why it could not */
  fun trade(world: World, viewerId: EntityId, merchantId: EntityId, lines: List<ShopTradeLine>, expectedBalance: Long): OpError?
}
