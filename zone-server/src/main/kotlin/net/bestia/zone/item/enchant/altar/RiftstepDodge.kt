package net.bestia.zone.item.enchant.altar

import net.bestia.zone.battle.StatusEffectService
import net.bestia.zone.battle.attack.Dodges
import net.bestia.zone.battle.ecs.effects.StatusEffects
import net.bestia.zone.battle.ecs.status.CombatStats
import net.bestia.zone.battle.status.StatusEffectId
import net.bestia.zone.ecs.core.World
import net.bestia.zone.movement.ForcedMovement
import net.bestia.zone.movement.ecs.Position
import net.bestia.zone.util.EntityId
import org.springframework.stereotype.Component

/** A Riftstep wearer that dodges a blow blinks away from its attacker, then not again until its marker runs out. */
@Component
class RiftstepDodge(
  private val forced: ForcedMovement,
  private val statusEffects: StatusEffectService,
) : Dodges {

  override fun dodged(world: World, targetId: EntityId, attackerId: EntityId) {
    val cooldown = world.get(targetId, CombatStats::class)?.values?.riftstepCooldownSeconds ?: 0
    if (cooldown <= 0) return
    if (world.get(targetId, StatusEffects::class)?.hasEffect(StatusEffectId.RIFTSTEP_SPENT.id) == true) return
    val attackerAt = world.get(attackerId, Position::class)?.toVec3L() ?: return

    if (forced.awayFrom(world, targetId, attackerAt, BLINK_TILES) > 0) {
      statusEffects.applyEffect(world, targetId, StatusEffectId.RIFTSTEP_SPENT, level = 1, durationSeconds = cooldown.toDouble())
    }
  }

  private companion object {
    const val BLINK_TILES = 4
  }
}
