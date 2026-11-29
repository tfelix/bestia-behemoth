package net.bestia.zone.faction.temple

import net.bestia.zone.ecs.core.ComponentClassSet
import net.bestia.zone.ecs.core.Phase
import net.bestia.zone.ecs.core.Schedule
import net.bestia.zone.ecs.core.System
import net.bestia.zone.ecs.core.World
import net.bestia.zone.prop.ecs.construction.ConstructionSite
import org.springframework.stereotype.Component

/** Lets go of temple sites that were destroyed or left unworked too long. */
@Component
class TempleUpkeepSystem(
  private val sites: TempleSites,
) : System {

  override val schedule: Schedule = Schedule.EverySeconds(60f)
  override val phase = Phase.UPKEEP

  override val reads: ComponentClassSet = setOf(ConstructionSite::class)
  override val writes: ComponentClassSet = emptySet()

  override fun update(world: World, deltaTime: Float) {
    sites.expire(world)
  }
}
