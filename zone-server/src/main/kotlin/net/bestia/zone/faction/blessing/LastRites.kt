package net.bestia.zone.faction.blessing

import net.bestia.zone.battle.status.StatusEffectScript
import net.bestia.zone.battle.status.StatusEffectTickContext
import net.bestia.zone.battle.status.StatusValueRecalcContext
import net.bestia.zone.ecs.core.World
import net.bestia.zone.entity.ecs.Dead
import net.bestia.zone.faction.FactionConfig
import net.bestia.zone.util.EntityId
import org.springframework.stereotype.Component

/**
 * `status_effects.yml` id 332 (`LAST_RITES`): a blessing the priest sells. The bearer's next death costs no EXP.
 * The rites cover one death only, so they end once `PlayerDeathSystem` has spared the EXP of a body.
 */
@Component
class LastRites(private val config: FactionConfig) : StatusEffectScript {

  override val tickIntervalSeconds: Float = 1f

  override fun durationSeconds(level: Int): Double {
    return config.temples.lastRitesMinutes * 60.0
  }

  override fun apply(
    world: World,
    entityId: EntityId,
    context: StatusValueRecalcContext,
    level: Int,
    sourceEntityId: EntityId?
  ) {
    context.keepsExpOnDeath = true
  }

  override fun onTick(context: StatusEffectTickContext) {
    val deathWasCharged = context.world.get(context.hostId, Dead::class)?.resolved == true
    if (deathWasCharged) {
      context.removeSelf()
    }
  }
}
