package net.bestia.zone.blackboard

import net.bestia.zone.geometry.Vec3L
import net.bestia.zone.world.settlement.DoorSpots
import net.bestia.zone.world.settlement.StartTownMarkets
import org.springframework.stereotype.Component

/**
 * Where the start towns' boards stand: beside the market hall's door, so new players find quests where they
 * already go to trade. The world makes no boards, so these are placed at every boot and never stored.
 */
@Component
class StartTownBoards(
  private val markets: StartTownMarkets,
  private val doorSpots: DoorSpots,
) {

  fun spots(): List<Vec3L> {
    return markets.halls().mapNotNull { doorSpots.besideDoor(it.building, ASIDE_METRES) }
  }

  companion object {
    const val ASIDE_METRES = 3.0
  }
}
