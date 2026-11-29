package net.bestia.zone.faction.ascendancy

import net.bestia.zone.battle.status.StatusValueRecalcContext
import net.bestia.zone.faction.FactionConfig
import org.springframework.stereotype.Component

/** `status_effects.yml` id 316 (`CHAOS_ASCENDANCY`): Chaos is offense, so more damage against anything. */
@Component
class ChaosAscendancy(config: FactionConfig) : Ascendancy(config) {

  override fun grant(context: StatusValueRecalcContext, percent: Int) {
    context.addDamageDealt(percent, anyTarget = true)
  }
}
