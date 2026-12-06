package net.bestia.zone.economy

import net.bestia.zone.ecs.core.ComponentClassSet
import net.bestia.zone.ecs.core.World
import net.bestia.zone.util.EntityId
import org.springframework.stereotype.Service

/** A trader's standing with a town, then every [PriceAdjustment] on top. What the shops ask for. */
@Service
class PersonalPrices(
  private val standing: TraderStanding,
  private val adjustments: List<PriceAdjustment>,
) {

  /** What [priceFor] reads, for a system that asks it from inside the tick. */
  val reads: ComponentClassSet = standing.reads + adjustments.flatMap { it.reads }

  /** What [trader] pays and is paid at [merchant]'s counter in [settlement], or null when the merchant refuses. */
  fun priceFor(world: World, trader: EntityId, settlement: Int, merchant: EntityId): PersonalPrice? {
    val base = standing.priceFor(world, trader, settlement, merchant) ?: return null

    return adjustments.fold(base) { price, adjustment -> adjustment.adjust(world, trader, settlement, price) }
  }
}
