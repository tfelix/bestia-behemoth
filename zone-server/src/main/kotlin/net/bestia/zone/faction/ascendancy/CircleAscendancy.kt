package net.bestia.zone.faction.ascendancy

import net.bestia.zone.battle.status.StatusValueRecalcContext
import net.bestia.zone.faction.FactionConfig
import org.springframework.stereotype.Component

/** `status_effects.yml` id 318 (`CIRCLE_ASCENDANCY`): the Circle is tempo, so faster cooldowns and regeneration. */
@Component
class CircleAscendancy(config: FactionConfig) : Ascendancy(config) {

  override fun grant(context: StatusValueRecalcContext, percent: Int) {
    context.addCooldownRecovery(percent)
    context.addHpRegen(percent = percent)
    context.addManaRegen(percent = percent)
  }
}
