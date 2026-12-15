package net.bestia.zone.townsfolk.smith

import kotlin.math.ceil
import net.bestia.zone.economy.CoinPayments
import net.bestia.zone.economy.EconomyConfig
import net.bestia.zone.economy.SettlementEconomyService
import net.bestia.zone.economy.SettlementMarket
import net.bestia.zone.ecs.core.World
import net.bestia.zone.entity.GameMetrics.CoinSource
import net.bestia.zone.item.ecs.ItemOwner
import net.bestia.zone.item.repair.GearMender
import net.bestia.zone.util.EntityId
import org.springframework.stereotype.Service

/**
 * A town smith mends every worn piece a player carries or wears, for coins that go to the world reserve. It is the
 * repair for masters without Equipment Repair, so a piece costs more than the materials of a forge repair in that
 * town, and less than a repair kit. Tick only.
 */
@Service
class SmithRepairService(
  private val economy: SettlementEconomyService,
  private val mender: GearMender,
  private val coins: CoinPayments,
  config: EconomyConfig,
) {

  private val priceFactor = config.repair.priceFactor

  /** [total] is what mending [pieces] costs in the town the quote was made for. */
  data class Quote(val pieces: Int, val total: Long)

  sealed interface Outcome {
    data class Done(val pieces: Int) : Outcome
    data class CannotAfford(val total: Long) : Outcome

    /** The price or the worn gear moved since the player saw the old quote; [quote] is the new one. */
    data class PriceChanged(val quote: Quote) : Outcome
    data object NothingToMend : Outcome
  }

  /** Null in a settlement with no market, where nobody can say what the iron costs. */
  fun quote(world: World, holderId: EntityId, settlement: Int): Quote? {
    val market = economy.marketOf(settlement) ?: return null
    val pieces = nextOrder(world, holderId).size

    return Quote(pieces, pieces * pricePerPiece(market))
  }

  /** [quotedTotal] is the price the player agreed to. Anything else means they have not seen this price. */
  fun repair(world: World, holderId: EntityId, settlement: Int, quotedTotal: Long): Outcome? {
    val quote = quote(world, holderId, settlement) ?: return null
    val masterId = ItemOwner.of(world, holderId)?.masterId ?: return null

    return when {
      quote.pieces == 0 -> Outcome.NothingToMend
      quote.total != quotedTotal -> Outcome.PriceChanged(quote)
      !coins.pay(world, holderId, masterId, quote.total, CoinSource.REPAIR) -> Outcome.CannotAfford(quote.total)
      else -> mendAll(world, holderId)
    }
  }

  private fun mendAll(world: World, holderId: EntityId): Outcome {
    val order = nextOrder(world, holderId)
    order.forEach { mender.mend(world, holderId, it) }

    return Outcome.Done(order.size)
  }

  private fun nextOrder(world: World, holderId: EntityId) = mender.wornOut(world, holderId).take(MAX_PIECES_PER_ORDER)

  /**
   * What the town charges for the iron and fuel of one forge repair, times the factor, but never more than a repair
   * kit there. Charcoal stands in for the recipe's coal, which no town trades.
   */
  private fun pricePerPiece(market: SettlementMarket): Long {
    val materials = market.priceOf(IRON_INGOT) + market.priceOf(CHARCOAL)
    val cheapestKit = minOf(market.priceOf(WEAPON_REPAIR_KIT), market.priceOf(ARMOR_REPAIR_KIT))

    return ceil(minOf(materials * priceFactor, cheapestKit)).toLong()
  }

  companion object {
    /**
     * A hoarder of broken swords comes back for the rest. Keeps the price small enough to travel in a conversation
     * topic id, at even the dearest town's kit price.
     */
    const val MAX_PIECES_PER_ORDER = 20

    private const val IRON_INGOT = "iron_ingot"
    private const val CHARCOAL = "charcoal"
    private const val WEAPON_REPAIR_KIT = "weapon_repair_kit"
    private const val ARMOR_REPAIR_KIT = "armor_repair_kit"
  }
}
