package net.bestia.zone.faction.ascendancy

import net.bestia.zone.battle.status.StatusValueRecalcContext
import net.bestia.zone.faction.FactionConfig
import org.springframework.stereotype.Component

/** `status_effects.yml` id 317 (`ETERNITY_ASCENDANCY`): Eternity is endurance, so more max HP and max mana. */
@Component
class EternityAscendancy(config: FactionConfig) : Ascendancy(config) {

  override fun grant(context: StatusValueRecalcContext, percent: Int) {
    context.addMaxPools(hpPercent = percent, manaPercent = percent)
  }
}
