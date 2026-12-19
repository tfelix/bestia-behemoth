package net.bestia.zone.economy

import net.bestia.zone.cluster.OwnedCells
import net.bestia.zone.geometry.Vec3L
import net.bestia.zone.world.WorldService
import net.bestia.zone.world.settlement.SettlementSiteIndex
import org.springframework.stereotype.Component

/** Which towns' books this node keeps: those whose centre lies on its ground. A town moves between nodes whole. */
@Component
class OwnTowns(
  private val sites: SettlementSiteIndex,
  private val owned: OwnedCells,
  private val worldService: WorldService,
) {

  fun isOwn(settlement: Int): Boolean {
    if (owned.ownsTheWholeWorld()) return true
    // A settlement without a site has no ground, so no node keeps books for it.
    val centre = sites.siteOf(settlement)?.centre ?: return false
    val voxelSize = worldService.config.voxelSize

    return owned.owns(Vec3L(Math.round(centre.x / voxelSize), Math.round(centre.y / voxelSize), 0))
  }
}
