package net.bestia.zone.faction.ascendancy

import net.bestia.worldgen.core.Faction
import net.bestia.zone.faction.FactionConfig
import org.springframework.stereotype.Component

/** `status_effects.yml` id 318 (`CIRCLE_ASCENDANCY`), see [Ascendancy]. */
@Component
class CircleAscendancy(config: FactionConfig) : Ascendancy(config) {

  override val faction: Faction = Faction.CIRCLE
}
