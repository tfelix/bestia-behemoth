package net.bestia.zone.artificer.harvester

import net.bestia.zone.ecs.core.ComponentClassSet
import net.bestia.zone.ecs.core.Phase
import net.bestia.zone.ecs.core.Schedule
import net.bestia.zone.ecs.core.System
import net.bestia.zone.ecs.core.World
import net.bestia.zone.prop.PlayerStructureRegistry
import net.bestia.zone.prop.device.DeviceStateSender
import org.springframework.stereotype.Component as SpringComponent

/**
 * Grows every Mana Harvester's crystals on wall-clock time, owner online or not, and tells an online owner when one
 * comes out. A harvester whose structure is gone is forgotten.
 */
@SpringComponent
class HarvesterSystem(
  private val structures: PlayerStructureRegistry,
  private val harvesters: Harvesters,
  private val work: HarvesterWork,
  private val device: HarvesterDevice,
  private val states: DeviceStateSender,
) : System {

  override val phase = Phase.ACTIONS
  override val schedule: Schedule = Schedule.EverySeconds(1f)
  override val reads: ComponentClassSet = emptySet()
  override val writes: ComponentClassSet = emptySet()

  override fun update(world: World, deltaTime: Float) {
    for (harvester in harvesters.all().toList()) {
      val structure = structures.of(harvester.structureId)
      if (structure == null) {
        harvesters.remove(harvester.structureId)
        continue
      }

      val (_, changed) = work.advance(harvester, structure.position)
      if (changed) states.send(structure, device.view(world, structure))
    }
  }
}
