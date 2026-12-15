package net.bestia.zone.pantheon

import net.bestia.worldgen.civ.BuildingFunction
import net.bestia.zone.geometry.Vec3L
import net.bestia.zone.townsfolk.perception.SettlementFeasts
import net.bestia.zone.world.WorldService
import net.bestia.zone.world.settlement.SettlementSiteIndex
import org.springframework.stereotype.Service

/** The god's feast gathers before the temple door, a town's own week in its square. */
@Service
class FeastGrounds(
  private val calendar: FeastCalendar,
  private val sites: SettlementSiteIndex,
  private val worldService: WorldService,
) : SettlementFeasts {

  override fun feastSpot(settlement: Int, day: Long): Vec3L? {
    val feast = calendar.feastOn(settlement, day) ?: return null
    val site = sites.siteOf(settlement) ?: return null
    val temple = site.buildingsOf(BuildingFunction.TEMPLE).firstOrNull()
    if (feast.kind != FeastKind.PATRON || temple == null) return sites.standingAt(site.centre)

    val doorstep = sites.doorstepOf(temple)
    val out = (temple.door - temple.centre).normalized()
    val metres = worldService.config.voxelSize

    return Vec3L(
      doorstep.x + Math.round(out.x * BEFORE_THE_DOOR_METRES / metres),
      doorstep.y + Math.round(out.y * BEFORE_THE_DOOR_METRES / metres),
      doorstep.z,
    )
  }

  private companion object {
    /** Clear of the Envoys, the treasury box and the statue, which stand along the façade. */
    const val BEFORE_THE_DOOR_METRES = 6.0
  }
}
