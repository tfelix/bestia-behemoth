package net.bestia.zone.worldboss.ecs

import net.bestia.zone.ecs.core.ComponentClassSet
import net.bestia.zone.ecs.core.Phase
import net.bestia.zone.ecs.core.Schedule
import net.bestia.zone.ecs.core.System
import net.bestia.zone.ecs.core.World
import net.bestia.zone.prop.PropRemoval
import net.bestia.zone.world.GroundOfThisNode
import net.bestia.zone.world.WorldService
import net.bestia.zone.world.time.BestiaClock
import net.bestia.zone.worldboss.WorldBosses
import net.bestia.zone.worldboss.agenda.BossRaids
import net.bestia.zone.worldboss.agenda.BossTerritory
import org.springframework.stereotype.Component

/** Brings down the house a raiding world boss stands at, seen or unseen, on the node the house stands on. */
@Component
class WorldBossRaidSystem(
  private val bosses: WorldBosses,
  private val raids: BossRaids,
  private val territory: BossTerritory,
  private val ownGround: GroundOfThisNode,
  private val worldService: WorldService,
  private val clock: BestiaClock,
) : System {
  override val phase = Phase.SPAWN
  override val schedule: Schedule = Schedule.EverySeconds(1f)
  override val after = setOf(WorldBossBodies::class)

  override val writes: ComponentClassSet = PropRemoval.WRITES

  override fun update(world: World, deltaTime: Float) {
    if (!worldService.isLoaded) return
    val now = clock.now().absoluteSecond

    for (state in bosses.states()) {
      val raid = state.raid?.takeIf { state.isWreckingAt(now) } ?: continue
      val at = territory.standingAt(state.positionAt(now)) ?: continue
      if (ownGround.has(at)) raids.wreck(world, raid)
    }
  }
}
