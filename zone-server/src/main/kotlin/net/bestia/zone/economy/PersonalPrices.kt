package net.bestia.zone.economy

import net.bestia.zone.ecs.core.ComponentClassSet
import net.bestia.zone.ecs.core.World
import net.bestia.zone.honor.HonorService
import net.bestia.zone.util.EntityId
import org.springframework.context.annotation.Primary
import org.springframework.stereotype.Service

/** A trader's standing with a town, then every [PriceAdjustment] on top. What the shops ask for. */
@Primary
@Service
class PersonalPrices(
  private val honor: HonorService,
  private val adjustments: List<PriceAdjustment>,
) : TraderStanding {

  override val reads: ComponentClassSet = honor.reads + adjustments.flatMap { it.reads }

  override fun priceFor(world: World, trader: EntityId, settlement: Int, merchant: EntityId): PersonalPrice? {
    val standing = honor.priceFor(world, trader, settlement, merchant) ?: return null

    return adjustments.fold(standing) { price, adjustment -> adjustment.adjust(world, trader, settlement, price) }
  }
}
