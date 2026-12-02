package net.bestia.zone.artificer.altar

import net.bestia.zone.battle.Healing
import net.bestia.zone.battle.ecs.status.CombatStats
import net.bestia.zone.battle.ecs.status.Health
import net.bestia.zone.battle.ecs.status.HpRegenSystem
import net.bestia.zone.battle.ecs.status.InCombat
import net.bestia.zone.battle.ecs.status.StaminaExhaustionSystem
import net.bestia.zone.crafting.repair.ecs.RepairSystem
import net.bestia.zone.ecs.core.ComponentClassSet
import net.bestia.zone.ecs.core.Phase
import net.bestia.zone.ecs.core.Schedule
import net.bestia.zone.ecs.core.System
import net.bestia.zone.ecs.core.World
import net.bestia.zone.entity.ecs.Dead
import org.springframework.stereotype.Component as SpringComponent

/**
 * A Rejuvenation enchantment's share of max HP every 10 s, in a fight too: unlike natural regeneration it is the
 * armour's doing, not the body's, so neither [InCombat] nor exhaustion stops it.
 */
@SpringComponent
class RejuvenationSystem : System {
  override val phase = Phase.RECOVERY
  override val after = setOf(HpRegenSystem::class, StaminaExhaustionSystem::class, RepairSystem::class)

  override val schedule: Schedule = Schedule.EverySeconds(INTERVAL_SECONDS)
  override val reads: ComponentClassSet = setOf(CombatStats::class, Dead::class)
  override val writes: ComponentClassSet = setOf(Health::class)

  override fun update(world: World, deltaTime: Float) {
    world.query(CombatStats::class, Health::class).each { id ->
      val permille = get<CombatStats>().values.rejuvenationPermille
      if (permille <= 0 || world.has(id, Dead::class)) return@each

      val health = get<Health>()
      if (health.current >= health.max) return@each
      Healing.heal(world, id, (health.max * permille / 1000).coerceAtLeast(1))
    }
  }

  private companion object {
    const val INTERVAL_SECONDS = 10f
  }
}
