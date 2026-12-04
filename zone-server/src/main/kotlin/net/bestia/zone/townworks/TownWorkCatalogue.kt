package net.bestia.zone.townworks

import net.bestia.worldgen.pop.BusinessCatalogue
import net.bestia.zone.economy.EconomyConfig
import net.bestia.zone.economy.SettlementEconomyService
import net.bestia.zone.world.settlement.SettlementSiteIndex
import org.springframework.stereotype.Component
import kotlin.math.roundToLong

/** Which works a town lists, what each costs and what it promises. Tick thread, like the books it reads. */
@Component
class TownWorkCatalogue(
  private val economy: SettlementEconomyService,
  private val sites: SettlementSiteIndex,
  private val config: EconomyConfig,
) {

  fun goalOf(work: TownWork): Long {
    return when (work) {
      TownWork.POST_OFFICE_UPGRADE -> config.townWorks.postOffice.goal
    }
  }

  /** Only a town with a purse of its own lists works, so never a player town or a fallen one. */
  fun offeredIn(settlement: Int): List<TownWork> {
    if (economy.referenceOf(settlement) == null) return emptyList()

    return TownWork.entries.filter { isPossibleIn(it, settlement) }
  }

  /** The numbers the client's description of [work] fills in, in order. */
  fun termsOf(work: TownWork): List<Long> {
    return when (work) {
      TownWork.POST_OFFICE_UPGRADE -> {
        val upgrade = config.townWorks.postOffice
        listOf(upgrade.levelBonus.toLong(), ((1.0 - upgrade.freightFactor) * 100).roundToLong())
      }
    }
  }

  private fun isPossibleIn(work: TownWork, settlement: Int): Boolean {
    return when (work) {
      TownWork.POST_OFFICE_UPGRADE -> sites.siteOf(settlement)?.buildingsFor(POST_OFFICE_BUSINESS)?.isNotEmpty() == true
    }
  }

  private companion object {
    /** Read off the site rather than from the post: the post office's level depends on these works. */
    val POST_OFFICE_BUSINESS = BusinessCatalogue.ALL.indexOfFirst { it.id == "post_office" }
  }
}
