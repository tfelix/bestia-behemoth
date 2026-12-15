package net.bestia.zone.faction.advantage

import net.bestia.worldgen.core.Faction
import net.bestia.zone.faction.FactionConfig
import org.springframework.stereotype.Component

/** `status_effects.yml` id 321 (`CIRCLE_ADVANTAGE`), see [Advantage]. */
@Component
class CircleAdvantage(config: FactionConfig) : Advantage(config) {

  override val faction: Faction = Faction.CIRCLE
}
