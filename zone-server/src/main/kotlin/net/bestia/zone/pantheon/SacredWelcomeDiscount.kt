package net.bestia.zone.pantheon

import net.bestia.zone.economy.PersonalPrice
import net.bestia.zone.economy.PriceAdjustment
import net.bestia.zone.ecs.core.ComponentClassSet
import net.bestia.zone.ecs.core.World
import net.bestia.zone.util.EntityId
import org.springframework.stereotype.Component

/** A town's shops ask less of a master who keeps its sacred beast, see [SacredWelcomeSystem]. */
@Component
class SacredWelcomeDiscount : PriceAdjustment {

  override val reads: ComponentClassSet = setOf(SacredWelcome::class)

  override fun adjust(world: World, trader: EntityId, settlement: Int, price: PersonalPrice): PersonalPrice {
    if (world.get(trader, SacredWelcome::class)?.settlement != settlement) return price

    return PersonalPrice(price.buyFactor * (1.0 - DISCOUNT), price.sellFactor)
  }

  private companion object {
    const val DISCOUNT = 0.05
  }
}
