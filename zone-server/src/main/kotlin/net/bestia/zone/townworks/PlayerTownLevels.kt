package net.bestia.zone.townworks

import net.bestia.zone.settlement.Town
import net.bestia.zone.settlement.TownFellEvent
import net.bestia.zone.settlement.TownLevel
import net.bestia.zone.settlement.TownLevels
import org.springframework.context.event.EventListener
import org.springframework.stereotype.Component

/** The gold a player town's people gave toward its next level, kept as town works on the town's settlement index. */
@Component
class PlayerTownLevels(
  private val works: TownWorks,
  levels: TownLevels,
) {

  init {
    levels.onFunding(::fundedLevel)
  }

  private fun fundedLevel(town: Town): TownLevel {
    return when {
      works.isBuilt(town.settlementIndex, TownWork.CITY_LEVEL) -> TownLevel.CITY
      works.isBuilt(town.settlementIndex, TownWork.TOWN_LEVEL) -> TownLevel.TOWN
      else -> TownLevel.VILLAGE
    }
  }

  /** A town that rises again on the spot starts from nothing. */
  @EventListener
  fun onFell(event: TownFellEvent) {
    works.forget(Town.PLAYER_SETTLEMENT_BASE + event.townId.toInt())
  }
}
