package net.bestia.zone.battle.ammo

import net.bestia.zone.battle.StatusEffectService
import net.bestia.zone.battle.damage.Damage
import net.bestia.zone.battle.status.StatusEffectId
import net.bestia.zone.ecs.core.World
import net.bestia.zone.util.EntityId
import org.springframework.stereotype.Component

/** The Bolas: cords that wrap around the legs, so a landed throw may slow what it hits. */
@Component
class Ensnaring(private val statusEffects: StatusEffectService) : AmmoEffect {

  override fun onHit(world: World, attackerId: EntityId, targetId: EntityId, damage: Damage) {
    statusEffects.tryInflict(world, targetId, StatusEffectId.SLOWED, 1, attackerId, CHANCE_PERCENT)
  }

  companion object {
    const val CHANCE_PERCENT = 25
  }
}
