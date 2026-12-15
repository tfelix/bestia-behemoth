package net.bestia.zone.world.settlement

import net.bestia.zone.geometry.Vec3L
import org.springframework.stereotype.Service

/**
 * The settlement a point lies in. Split off for [ShelterDoors]'s reason: the real answer needs a generated world,
 * and an AI scenario test has none.
 */
fun interface TownCovering {

  /** The settlement covering [at], in position units, or null out in the country. */
  fun settlementAt(at: Vec3L): Int?
}

@Service
class SettlementTownCovering(private val sites: SettlementSiteIndex) : TownCovering {

  override fun settlementAt(at: Vec3L): Int? {
    return sites.siteCovering(at.x, at.y)?.index
  }
}
