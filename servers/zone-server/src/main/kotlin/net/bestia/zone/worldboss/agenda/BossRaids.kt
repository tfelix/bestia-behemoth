package net.bestia.zone.worldboss.agenda

import net.bestia.zone.ecs.core.World
import net.bestia.zone.ecs.core.WorldView
import net.bestia.zone.navigation.route.GroundRoute.Point
import net.bestia.zone.place.ecs.ProvinceService
import net.bestia.zone.prop.SettlementFateService
import net.bestia.zone.world.WorldService
import net.bestia.zone.world.settlement.SettlementSite
import net.bestia.zone.world.settlement.SettlementSiteIndex
import net.bestia.zone.world.settlement.StartTownMarkets
import net.bestia.zone.worldboss.WorldBossConfig
import net.bestia.zone.worldboss.WorldBossState
import org.springframework.stereotype.Component
import java.time.Clock
import java.time.Duration
import kotlin.math.hypot

/**
 * Which town a world boss marches on and what it wrecks there. Start towns, sanctuaries and the towns of players are
 * spared. The houses are built up again after a while, so a raid never makes a town fall: that is the Destroyer's.
 */
@Component
class BossRaids(
  private val sites: SettlementSiteIndex,
  private val fates: SettlementFateService,
  private val startTowns: StartTownMarkets,
  private val provinces: ProvinceService,
  private val worldService: WorldService,
  private val config: WorldBossConfig,
  private val world: WorldView,
  private val clock: Clock = Clock.systemUTC(),
) {

  /** A house to wreck, and the doorstep it is wrecked from. */
  data class Target(val settlement: Int, val building: Long, val at: Point)

  /** The house nearest to [from] in the nearest town in reach. From any thread. */
  fun firstTarget(from: Point): Target? {
    return world.read {
      townsNear(from).firstNotNullOfOrNull { settlement -> houseNear(settlement, from) }
    }
  }

  /**
   * The next standing house of the town [raid] is about, or null when it has fallen or none is left. From any thread.
   *
   * What the raid wrecked already is left out by its id: only the node the town stands on knows that it is down.
   */
  fun nextTarget(raid: WorldBossState.Raid, from: Point): Target? {
    return world.read {
      if (fates.hasFallen(raid.settlement)) null else houseNear(raid.settlement, from, except = raid.buildings)
    }
  }

  /** Brings the house down until its people have built it up again. On the tick; does nothing the second time. */
  fun wreck(world: World, raid: WorldBossState.Raid) {
    val rebuiltAt = clock.instant().plus(Duration.ofHours(config.rebuiltAfterHours))
    fates.wreck(world, raid.settlement, raid.buildings.last(), rebuiltAt)
  }

  private fun townsNear(from: Point): List<Int> {
    val metres = worldService.config.voxelSize
    val x = from.x * metres
    val y = from.y * metres

    return sites.entries()
      .map { it to hypot(it.x - x, it.y - y) }
      .filter { (town, distance) -> distance <= config.raidReachMetres && isRaided(town.index, town.x, town.y) }
      .sortedBy { (_, distance) -> distance }
      .map { (town, _) -> town.index }
  }

  private fun isRaided(settlement: Int, x: Double, y: Double): Boolean {
    return !fates.hasFallen(settlement) && !startTowns.isStartTown(settlement) && !provinces.isSanctuaryAt(x, y)
  }

  private fun houseNear(settlement: Int, from: Point, except: List<Long> = emptyList()): Target? {
    val house = fates.housesOf(settlement).filter { it.propId !in except && fates.isStanding(it.propId) }
      .minByOrNull { doorOf(it).distanceTo(from) } ?: return null

    return Target(settlement, house.propId, doorOf(house))
  }

  private fun doorOf(house: SettlementSite.Building): Point {
    val at = sites.doorstepOf(house)

    return Point(at.x, at.y)
  }
}
