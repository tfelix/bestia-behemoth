package net.bestia.zone.cards.dealer

import io.github.oshai.kotlinlogging.KotlinLogging
import net.bestia.worldgen.civ.BuildingFunction
import net.bestia.zone.blackboard.StartTownBoards
import net.bestia.zone.cards.CardsConfig
import net.bestia.zone.geometry.Vec3L
import net.bestia.zone.world.WorldService
import net.bestia.zone.world.settlement.DoorSpots
import net.bestia.zone.world.settlement.SettlementSiteIndex
import org.springframework.stereotype.Component

/**
 * Where the card dealers stand: beside the market hall of the most populous settlements, the capital included. This
 * is not the start towns' set, which leaves the capital out. Tick thread only, like [SettlementSiteIndex].
 */
@Component
class CardDealerTowns(
  private val worldService: WorldService,
  private val siteIndex: SettlementSiteIndex,
  private val doorSpots: DoorSpots,
  private val config: CardsConfig,
) {

  class Stand(val settlementIndex: Int, val at: Vec3L)

  fun stands(): List<Stand> {
    return largestSettlements().mapNotNull { index ->
      val site = siteIndex.siteOf(index) ?: return@mapNotNull null
      val building = site.buildingsOf(BuildingFunction.MARKET).firstOrNull() ?: site.buildings.firstOrNull()
      // The other side of the door from a start town's quest board, which may stand at the same hall.
      val at = building?.let { doorSpots.besideDoor(it, -StartTownBoards.ASIDE_METRES) }
      if (at == null) {
        LOG.warn { "Settlement $index has no door to put a card dealer beside" }
        return@mapNotNull null
      }

      Stand(index, at)
    }
  }

  private fun largestSettlements(): List<Int> {
    val chronicle = worldService.generated.world.chronicle

    return siteIndex.entries().map { it.index }
      .sortedWith(compareByDescending<Int> { chronicle.settlements[it].population }.thenBy { it })
      .take(config.dealer.towns)
  }

  private companion object {
    val LOG = KotlinLogging.logger { }
  }
}
