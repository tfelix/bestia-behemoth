package net.bestia.zone.blackboard

import net.bestia.zone.geometry.Vec3L
import net.bestia.zone.postal.office.PostOffices
import net.bestia.zone.world.settlement.SettlementSiteIndex
import org.springframework.stereotype.Component

/** The settlement a board stands in, named as the post names it: a generated town by its index, a player town above. */
@Component
class BoardTowns(
  private val sites: SettlementSiteIndex,
  private val offices: PostOffices,
) {

  fun settlementAt(at: Vec3L): Int? {
    return sites.siteCovering(at.x, at.y)?.index ?: offices.playerOfficeAt(at)?.settlement
  }
}
