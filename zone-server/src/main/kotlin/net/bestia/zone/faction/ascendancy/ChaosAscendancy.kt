package net.bestia.zone.faction.ascendancy

import net.bestia.worldgen.core.Faction
import net.bestia.zone.faction.FactionConfig
import org.springframework.stereotype.Component

/** `status_effects.yml` id 316 (`CHAOS_ASCENDANCY`), see [Ascendancy]. */
@Component
class ChaosAscendancy(config: FactionConfig) : Ascendancy(config) {

  override val faction: Faction = Faction.CHAOS
}
