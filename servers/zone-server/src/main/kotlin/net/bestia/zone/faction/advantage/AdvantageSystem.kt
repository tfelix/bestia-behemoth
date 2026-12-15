package net.bestia.zone.faction.advantage

import net.bestia.worldgen.core.Faction
import net.bestia.zone.battle.StatusEffectService
import net.bestia.zone.battle.ecs.effects.StatusEffects
import net.bestia.zone.battle.ecs.status.IsStatusValueDirty
import net.bestia.zone.battle.status.RemovalReason
import net.bestia.zone.battle.status.StatusEffectId
import net.bestia.zone.ecs.core.ComponentClassSet
import net.bestia.zone.ecs.core.Phase
import net.bestia.zone.ecs.core.Schedule
import net.bestia.zone.ecs.core.System
import net.bestia.zone.ecs.core.World
import net.bestia.zone.faction.ascendancy.AscendancySystem
import net.bestia.zone.identity.ecs.FactionMembership
import net.bestia.zone.util.EntityId
import org.springframework.stereotype.Component

/** Gives every sworn master its Order's Advantage from the last world, at the Order's Advantage Points. */
@Component
class AdvantageSystem(
  private val advantages: FactionAdvantages,
  private val statusEffects: StatusEffectService,
) : System {
  override val phase = Phase.UPKEEP
  override val after = setOf(AscendancySystem::class)
  override val schedule: Schedule = Schedule.EverySeconds(10f)

  override val reads: ComponentClassSet = setOf(FactionMembership::class)
  override val writes: ComponentClassSet = setOf(StatusEffects::class, IsStatusValueDirty::class)

  override fun update(world: World, deltaTime: Float) {
    world.query(FactionMembership::class).each { master ->
      val faction = get<FactionMembership>().faction
      keep(world, master, faction, faction?.let { advantages.pointsOf(it) } ?: 0)
    }
  }

  private fun keep(world: World, master: EntityId, sworn: Faction?, points: Int) {
    val effects = world.get(master, StatusEffects::class)
    for ((faction, status) in STATUS_OF) {
      val held = effects?.activeEffects?.firstOrNull { it.definitionId == status.id }?.level
      val wanted = points.takeIf { faction == sworn && it > 0 }
      if (held == wanted) {
        continue
      }
      if (held != null) {
        statusEffects.removeEffect(world, master, status.id, RemovalReason.EXPIRED)
      }
      if (wanted != null) {
        statusEffects.applyEffect(world, master, status, level = wanted)
      }
    }
  }

  private companion object {
    val STATUS_OF = mapOf(
      Faction.CHAOS to StatusEffectId.CHAOS_ADVANTAGE,
      Faction.ETERNITY to StatusEffectId.ETERNITY_ADVANTAGE,
      Faction.CIRCLE to StatusEffectId.CIRCLE_ADVANTAGE,
    )
  }
}
