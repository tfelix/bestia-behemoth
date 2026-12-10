package net.bestia.zone.cards.dealer

import net.bestia.zone.ecs.core.ComponentClassSet
import net.bestia.zone.ecs.core.Phase
import net.bestia.zone.ecs.core.Schedule
import net.bestia.zone.ecs.core.System
import net.bestia.zone.ecs.core.World
import net.bestia.zone.entity.ecs.Dead
import net.bestia.zone.weather.EnvironmentalExposureSystem
import org.springframework.stereotype.Component

/** Calls back the card dealers who were killed. */
@Component
class CardDealerSystem(
  private val dealers: CardDealers,
) : System {

  override val schedule: Schedule = Schedule.EverySeconds(60f)
  override val phase = Phase.UPKEEP
  // Exposure can kill a dealer too; it is counted as fallen on the same tick.
  override val after = setOf(EnvironmentalExposureSystem::class)

  override val reads: ComponentClassSet = setOf(Dead::class)
  override val writes: ComponentClassSet = setOf(CardDealer::class)

  override fun update(world: World, deltaTime: Float) {
    dealers.watch(world)
  }
}
