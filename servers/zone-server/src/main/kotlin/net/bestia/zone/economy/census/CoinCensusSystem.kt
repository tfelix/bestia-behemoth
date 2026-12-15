package net.bestia.zone.economy.census

import net.bestia.zone.ecs.core.ComponentClassSet
import net.bestia.zone.ecs.core.Phase
import net.bestia.zone.ecs.core.Schedule
import net.bestia.zone.ecs.core.System
import net.bestia.zone.ecs.core.World
import net.bestia.zone.economy.EconomyConfig
import net.bestia.zone.item.ecs.GroundItemStack
import org.springframework.stereotype.Component

@Component
class CoinCensusSystem(
  private val census: CoinCensus,
  config: EconomyConfig,
) : System {

  override val schedule: Schedule = Schedule.EverySeconds(config.census.intervalSeconds)
  override val phase = Phase.UPKEEP

  override val reads: ComponentClassSet = setOf(GroundItemStack::class)
  override val writes: ComponentClassSet = emptySet()

  override fun update(world: World, deltaTime: Float) {
    census.count(world)
  }
}
