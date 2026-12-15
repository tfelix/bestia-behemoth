package net.bestia.zone.faction.blessing

import net.bestia.worldgen.core.Faction
import net.bestia.zone.faction.FactionConfig
import org.springframework.stereotype.Component

/** `status_effects.yml` id 322 (`CHAOS_BLESSING`), see [Blessing]. */
@Component
class ChaosBlessing(config: FactionConfig) : Blessing(config) {

  override val faction: Faction = Faction.CHAOS
}
