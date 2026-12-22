package net.bestia.zone.townworks

import net.bestia.worldgen.pop.BusinessCatalogue
import net.bestia.zone.economy.EconomyConfig
import net.bestia.zone.economy.SettlementEconomyService
import net.bestia.zone.world.settlement.SettlementSiteIndex
import net.bestia.zone.settlement.Town
import net.bestia.zone.settlement.TownLevel
import net.bestia.zone.settlement.TownRegistry
import org.springframework.stereotype.Component
import kotlin.math.roundToLong

/** Which works a town lists, what each costs and what it promises. Tick thread, like the books it reads. */
@Component
class TownWorkCatalogue(
  private val economy: SettlementEconomyService,
  private val sites: SettlementSiteIndex,
  private val config: EconomyConfig,
  private val towns: TownRegistry,
  private val works: TownWorks,
) {

  fun goalOf(work: TownWork): Long {
    return when (work) {
      TownWork.POST_OFFICE_UPGRADE -> config.townWorks.postOffice.goal
      TownWork.TOWN_LEVEL -> config.townWorks.townLevel
      TownWork.CITY_LEVEL -> config.townWorks.cityLevel
    }
  }

  /**
   * A generated town lists works while it has a purse of its own, so not once it fell. A standing player town lists
   * the next level its people may fund.
   */
  fun offeredIn(settlement: Int): List<TownWork> {
    val townId = Town.idOf(settlement)
    if (townId != null) return levelWorksOf(townId, settlement)
    if (economy.referenceOf(settlement) == null) return emptyList()

    return TownWork.entries.filter { isPossibleIn(it, settlement) }
  }

  /** The name of the player town that is [settlement], or null for a generated one. */
  fun playerTownNameOf(settlement: Int): String? {
    return Town.idOf(settlement)?.let(towns::of)?.name
  }

  private fun levelWorksOf(townId: Long, settlement: Int): List<TownWork> {
    if (towns.of(townId)?.isStanding != true) return emptyList()
    if (!works.isBuilt(settlement, TownWork.TOWN_LEVEL)) return listOf(TownWork.TOWN_LEVEL)

    return listOf(TownWork.TOWN_LEVEL, TownWork.CITY_LEVEL)
  }

  /** The numbers the client's description of [work] fills in, in order. */
  fun termsOf(work: TownWork): List<Long> {
    return when (work) {
      TownWork.POST_OFFICE_UPGRADE -> {
        val upgrade = config.townWorks.postOffice
        listOf(upgrade.levelBonus.toLong(), ((1.0 - upgrade.freightFactor) * 100).roundToLong())
      }
      TownWork.TOWN_LEVEL -> listOf(TownLevel.TOWN.points.roundToLong())
      TownWork.CITY_LEVEL -> listOf(TownLevel.CITY.points.roundToLong())
    }
  }

  private fun isPossibleIn(work: TownWork, settlement: Int): Boolean {
    return when (work) {
      TownWork.POST_OFFICE_UPGRADE -> sites.siteOf(settlement)?.buildingsFor(POST_OFFICE_BUSINESS)?.isNotEmpty() == true
      TownWork.TOWN_LEVEL, TownWork.CITY_LEVEL -> false
    }
  }

  private companion object {
    /** Read off the site rather than from the post: the post office's level depends on these works. */
    val POST_OFFICE_BUSINESS = BusinessCatalogue.ALL.indexOfFirst { it.id == "post_office" }
  }
}
