package net.bestia.zone.artificer.altar

import net.bestia.zone.battle.ecs.status.CombatStats
import net.bestia.zone.battle.ecs.status.Mana
import net.bestia.zone.ecs.core.ComponentClassSet
import net.bestia.zone.ecs.core.Phase
import net.bestia.zone.ecs.core.System
import net.bestia.zone.ecs.core.World
import net.bestia.zone.movement.ecs.Position
import net.bestia.zone.prop.ecs.construction.ConstructionSystem
import net.bestia.zone.respawn.ecs.RespawnSystem
import net.bestia.zone.teleport.TeleportSystem
import net.bestia.zone.world.mana.ManaConcentrationService
import org.springframework.stereotype.Component as SpringComponent

/**
 * A Rift Siphon's kill: the wielder draws a share of its max mana out of the land around it, which then holds less.
 * A weapon that holds rifts back, a little at a time. Reads the kills of the tick before.
 */
@SpringComponent
class RiftSiphonSystem(
  private val kills: RiftSiphonKills,
  private val mana: ManaConcentrationService,
) : System {

  override val phase = Phase.ACTIONS
  override val after = setOf(ConstructionSystem::class, RespawnSystem::class, TeleportSystem::class)
  override val reads: ComponentClassSet = setOf(CombatStats::class, Position::class)
  override val writes: ComponentClassSet = setOf(Mana::class)

  override fun update(world: World, deltaTime: Float) {
    kills.drain().forEach { kill ->
      val percent = world.get(kill.sourceId, CombatStats::class)?.values?.riftSiphonManaPercent ?: 0
      if (percent <= 0) return@forEach
      val at = world.get(kill.sourceId, Position::class)?.toVec3L() ?: return@forEach
      val pool = world.get(kill.sourceId, Mana::class) ?: return@forEach

      pool.current += pool.max * percent / 100
      mana.release(at, -DRAWN_MOTES, DRAW_RADIUS_METRES)
    }
  }

  private companion object {
    /** Half what a Red crystal draws in a Mana Harvester. */
    const val DRAWN_MOTES = 2.4
    const val DRAW_RADIUS_METRES = 6.0
  }
}
