package net.bestia.zone.faction.temple

import net.bestia.zone.ecs.core.ComponentClassSet
import net.bestia.zone.ecs.core.Phase
import net.bestia.zone.ecs.core.Schedule
import net.bestia.zone.ecs.core.System
import net.bestia.zone.ecs.core.World
import net.bestia.zone.entity.ecs.Dead
import net.bestia.zone.prop.ecs.construction.ConstructionSite
import net.bestia.zone.weather.EnvironmentalExposureSystem
import org.springframework.stereotype.Component

/**
 * Lets go of temple sites that were destroyed or left unworked too long, calls back the temples' fallen people, and
 * counts their fallen guards.
 */
@Component
class TempleUpkeepSystem(
  private val sites: TempleSites,
  private val npcs: TempleNpcs,
  private val guards: TempleGuards,
) : System {

  override val schedule: Schedule = Schedule.EverySeconds(60f)
  override val phase = Phase.UPKEEP
  // Exposure can kill a temple's people too; they are counted as fallen on the same tick.
  override val after = setOf(EnvironmentalExposureSystem::class)

  override val reads: ComponentClassSet = setOf(ConstructionSite::class, Dead::class)
  override val writes: ComponentClassSet = setOf(TempleNpc::class, TempleGuard::class)

  override fun update(world: World, deltaTime: Float) {
    sites.expire(world)
    npcs.watch(world)
    guards.watch(world)
  }
}
