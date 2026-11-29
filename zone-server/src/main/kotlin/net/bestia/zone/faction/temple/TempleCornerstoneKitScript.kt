package net.bestia.zone.faction.temple

import net.bestia.zone.faction.FactionConfig
import net.bestia.zone.message.OutMessageProcessor
import net.bestia.zone.prop.PlayerStructureService
import org.springframework.stereotype.Component

/**
 * The Temple Cornerstone (`items.yml` id 799): a member of an Order puts it down, and its Order raises a temple
 * there. Envoys give one to a member who carries none.
 */
@Component
class TempleCornerstoneKitScript(
  structures: PlayerStructureService,
  config: FactionConfig,
  placement: TemplePlacement,
  sites: TempleSites,
  out: OutMessageProcessor,
) : CornerstoneKit(structures, config.temples.buildHours, placement, sites, out, citadel = false) {

  override val itemId = ITEM_ID

  companion object {
    const val ITEM_ID = 799L
  }
}
