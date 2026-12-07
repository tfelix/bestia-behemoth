package net.bestia.zone.postal.office

import net.bestia.worldgen.pop.BusinessCatalogue
import net.bestia.worldgen.vector.Vec2d
import net.bestia.zone.economy.EconomyConfig
import net.bestia.zone.entity.StaticEntityKind
import net.bestia.zone.geometry.Vec3L
import net.bestia.zone.postal.office.upgrade.OfficeUpgrades
import net.bestia.zone.prop.PlayerStructureRegistry
import net.bestia.zone.prop.StructureEntry
import net.bestia.zone.settlement.Town
import net.bestia.zone.settlement.TownRegistry
import net.bestia.zone.townworks.TownWork
import net.bestia.zone.townworks.TownWorks
import net.bestia.zone.world.WorldService
import net.bestia.zone.cartography.SettlementNames
import net.bestia.zone.world.settlement.SettlementSiteIndex
import net.bestia.zone.world.settlement.StartTownMarkets
import org.springframework.stereotype.Service

/**
 * The post offices: the ones the world generator placed, one in every village and town kept by a postmaster, and
 * the ones players built in their towns. See the postal page of the design docs. Tick-thread only, like
 * [SettlementSiteIndex].
 *
 * Both are named by an int, as parcels and masters store them: a settlement index for a generated office, and
 * [PLAYER_OFFICE_BASE] plus the town id for a player one.
 */
@Service
class PostOffices(
  private val worldService: WorldService,
  private val siteIndex: SettlementSiteIndex,
  private val startTowns: StartTownMarkets,
  private val towns: TownRegistry,
  private val structures: PlayerStructureRegistry,
  private val settlementNames: SettlementNames,
  private val townWorks: TownWorks,
  private val config: EconomyConfig,
) {

  /**
   * [level] 1 to 3 sets how often the coach leaves; see the design docs' office levels. A parcel sent from here
   * pays [freightFactor] of the usual fee.
   */
  data class Office(val settlement: Int, val name: String, val level: Int, val freightFactor: Double = 1.0)

  private val namesBySettlement: Map<Int, String>
    get() = settlementNames.all

  /** Every office that stands now, in every generated town. */
  fun standingOffices(): List<Office> {
    return namesBySettlement.keys.mapNotNull(::officeOf)
  }

  /** Every office that is open now, the ones players built in their towns too. */
  fun openOffices(): List<Office> {
    return standingOffices() + towns.all().mapNotNull { officeOf(it.settlementIndex) }
  }

  /** The office of [settlement], or null for a hamlet or a settlement that is not standing. */
  fun officeOf(settlement: Int): Office? {
    if (settlement >= PLAYER_OFFICE_BASE) return playerOfficeOf(settlement)

    val site = siteIndex.siteOf(settlement) ?: return null
    if (site.buildingsFor(POST_OFFICE_TYPE).isEmpty()) return null

    val name = namesBySettlement[settlement] ?: return null
    val level = if (startTowns.isStartTown(settlement)) START_TOWN_LEVEL else GENERATED_LEVEL

    return withUpgrade(Office(settlement, name, level))
  }

  /** What the town's funded post office upgrade adds, once it stands. */
  private fun withUpgrade(office: Office): Office {
    if (!townWorks.isBuilt(office.settlement, TownWork.POST_OFFICE_UPGRADE)) return office

    val upgrade = config.townWorks.postOffice
    return office.copy(level = minOf(HIGHEST_LEVEL, office.level + upgrade.levelBonus), freightFactor = upgrade.freightFactor)
  }

  /** Where the coach stops: the doorstep of the office's building. */
  fun doorOf(settlement: Int): Vec3L? {
    if (settlement >= PLAYER_OFFICE_BASE) return playerOfficeOf(settlement)?.let { buildingOf(townOf(settlement)!!) }

    val building = siteIndex.siteOf(settlement)?.buildingsFor(POST_OFFICE_TYPE)?.firstOrNull() ?: return null
    return siteIndex.doorstepOf(building)
  }

  /** Straight-line kilometres between two offices' settlements, for the docs' "within 10 km of home". */
  fun kmBetween(one: Int, other: Int): Double? {
    val a = centreMetresOf(one) ?: return null
    val b = centreMetresOf(other) ?: return null
    return a.distanceTo(b) / 1000.0
  }

  /** The office of the standing town around [position], if that town has finished one. */
  fun playerOfficeAt(position: Vec3L): Office? {
    val town = towns.standingAt(position) ?: return null

    return playerOfficeOf(PLAYER_OFFICE_BASE + town.id.toInt())
  }

  /** The open office nearest to [settlement]'s, other than it: where its mail and residents go when it closes. */
  fun successorOf(settlement: Int): Int? {
    val at = centreMetresOf(settlement) ?: return null
    val generated = namesBySettlement.keys.filter { officeOf(it) != null }
    val player = towns.all().map { PLAYER_OFFICE_BASE + it.id.toInt() }.filter { officeOf(it) != null }

    return (generated + player)
      .filter { it != settlement }
      .minByOrNull { centreMetresOf(it)?.distanceTo(at) ?: Double.MAX_VALUE }
  }

  /** Where [settlement]'s office stands, in metres. */
  fun centreMetresOf(settlement: Int): Vec2d? {
    if (settlement < PLAYER_OFFICE_BASE) return siteIndex.siteOf(settlement)?.centre

    val voxelSize = worldService.config.voxelSize
    val sign = townOf(settlement)?.sign ?: return null

    return Vec2d(sign.x * voxelSize, sign.y * voxelSize)
  }

  /** The post runs a player town's office: it has no postmaster hours, and rises a level for every upgrade. */
  private fun playerOfficeOf(settlement: Int): Office? {
    val town = townOf(settlement)?.takeIf { it.isStanding } ?: return null
    val building = buildingEntryOf(town) ?: return null
    val level = PLAYER_LEVEL + building.upgrades
    val freightFactor = if (level >= HIGHEST_LEVEL) OfficeUpgrades.TOP_LEVEL_FREIGHT_FACTOR else 1.0

    return Office(settlement, town.name, level, freightFactor)
  }

  private fun townOf(settlement: Int): Town? {
    return towns.of((settlement - PLAYER_OFFICE_BASE).toLong())
  }

  private fun buildingOf(town: Town): Vec3L? = buildingEntryOf(town)?.position

  private fun buildingEntryOf(town: Town): StructureEntry? {
    return structures.all().firstOrNull {
      it.kind == StaticEntityKind.POST_OFFICE && !it.isUnderConstruction &&
        towns.metresBetween(town.sign, it.position) <= town.size.radiusMetres
    }
  }

  /** The settlement a master's parcels go to: the one picked, else the one the master started in. */
  fun homeOf(homePostOffice: Int?, homeSettlementName: String): Int? {
    return homePostOffice ?: namesBySettlement.entries.firstOrNull { it.value == homeSettlementName }?.key
  }

  companion object {
    const val POST_OFFICE = "post_office"

    private val POST_OFFICE_TYPE = BusinessCatalogue.ALL.indexOfFirst { it.id == POST_OFFICE }

    const val PLAYER_OFFICE_BASE = Town.PLAYER_SETTLEMENT_BASE

    private const val PLAYER_LEVEL = 1
    private const val GENERATED_LEVEL = 2
    private const val START_TOWN_LEVEL = 3
    private const val HIGHEST_LEVEL = 3
  }
}
