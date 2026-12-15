package net.bestia.zone.questgen.offer

import net.bestia.zone.place.ecs.ProvinceService
import net.bestia.zone.world.settlement.SettlementSiteIndex
import org.springframework.stereotype.Component

/** The province a town lies in, so the director can spread the races for unique prizes over the world. */
@Component
class TownProvinces(
  private val sites: SettlementSiteIndex,
  private val provinces: ProvinceService,
) {

  fun provinceOf(town: Int): Int? {
    val centre = sites.siteOf(town)?.centre ?: return null

    return provinces.provinceAt(centre.x, centre.y)?.index
  }
}
