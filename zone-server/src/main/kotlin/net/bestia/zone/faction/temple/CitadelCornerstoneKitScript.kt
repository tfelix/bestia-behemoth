package net.bestia.zone.faction.temple

import net.bestia.zone.faction.FactionConfig
import net.bestia.zone.message.OutMessageProcessor
import net.bestia.zone.prop.PlayerStructureService
import org.springframework.stereotype.Component

/**
 * The Citadel Cornerstone (`items.yml` id 800): the Order's one citadel, raised once enough of its temples stand.
 * Envoys give one to a member of high rank while the Order may raise its citadel.
 */
@Component
class CitadelCornerstoneKitScript(
  structures: PlayerStructureService,
  config: FactionConfig,
  placement: TemplePlacement,
  sites: TempleSites,
  out: OutMessageProcessor,
) : CornerstoneKit(structures, config.temples.citadelBuildHours, placement, sites, out, citadel = true) {

  override val itemId = ITEM_ID

  companion object {
    const val ITEM_ID = 800L
  }
}
