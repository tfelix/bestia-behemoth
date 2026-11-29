package net.bestia.zone.faction.blessing

import net.bestia.worldgen.core.Faction
import net.bestia.zone.faction.FactionConfig
import org.springframework.stereotype.Component

/** `status_effects.yml` id 324 (`CIRCLE_BLESSING`), see [Blessing]. */
@Component
class CircleBlessing(config: FactionConfig) : Blessing(config) {

  override val faction: Faction = Faction.CIRCLE
}
