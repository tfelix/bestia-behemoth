package net.bestia.zone.townsfolk.ecs

import net.bestia.zone.spawn.ecs.ambient.AmbientSiteResolver
import net.bestia.zone.world.settlement.SettlementSiteIndex
import org.springframework.stereotype.Component

/** How strong a town's guards are: as strong as the strongest wild bestia around the town. */
@Component
class GuardLevels(
  private val sites: SettlementSiteIndex,
  private val danger: AmbientSiteResolver,
) {

  /** Null when the town is unknown, so the guard keeps the species' own level. */
  fun levelIn(settlement: Int): Int? {
    val centre = sites.siteOf(settlement)?.centre ?: return null

    return danger.levelsAt(centre.x, centre.y).last.coerceAtLeast(1)
  }
}
