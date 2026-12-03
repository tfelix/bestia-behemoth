package net.bestia.zone.faction.blessing

import net.bestia.zone.battle.status.StatusEffectScript
import net.bestia.zone.battle.status.StatusValueRecalcContext
import net.bestia.zone.ecs.core.World
import net.bestia.zone.faction.FactionConfig
import net.bestia.zone.util.EntityId
import org.springframework.stereotype.Component

/** `status_effects.yml` id 331 (`PILGRIMS_INSIGHT`): a blessing the priest sells. More EXP for a while. */
@Component
class PilgrimsInsight(private val config: FactionConfig) : StatusEffectScript {

  override fun durationSeconds(level: Int): Double {
    return config.temples.insightMinutes * 60.0
  }

  override fun apply(
    world: World,
    entityId: EntityId,
    context: StatusValueRecalcContext,
    level: Int,
    sourceEntityId: EntityId?
  ) {
    context.addExpGain(config.temples.insightExpPercent)
  }
}
