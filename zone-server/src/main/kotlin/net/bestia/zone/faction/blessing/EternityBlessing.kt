package net.bestia.zone.faction.blessing

import net.bestia.worldgen.core.Faction
import net.bestia.zone.faction.FactionConfig
import org.springframework.stereotype.Component

/** `status_effects.yml` id 323 (`ETERNITY_BLESSING`), see [Blessing]. */
@Component
class EternityBlessing(config: FactionConfig) : Blessing(config) {

  override val faction: Faction = Faction.ETERNITY
}
