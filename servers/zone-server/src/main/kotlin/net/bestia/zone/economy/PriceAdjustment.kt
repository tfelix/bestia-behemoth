package net.bestia.zone.economy

import net.bestia.zone.ecs.core.ComponentClassSet
import net.bestia.zone.ecs.core.World
import net.bestia.zone.util.EntityId

/** Something besides honor that moves one trader's prices in one town, applied on top of their standing. */
interface PriceAdjustment {

  val reads: ComponentClassSet

  fun adjust(world: World, trader: EntityId, settlement: Int, price: PersonalPrice): PersonalPrice
}
