package net.bestia.zone.faction.advantage

import net.bestia.worldgen.core.Faction
import net.bestia.zone.faction.FactionConfig
import org.springframework.stereotype.Component

/** `status_effects.yml` id 319 (`CHAOS_ADVANTAGE`), see [Advantage]. */
@Component
class ChaosAdvantage(config: FactionConfig) : Advantage(config) {

  override val faction: Faction = Faction.CHAOS
}
