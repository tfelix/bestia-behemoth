package net.bestia.zone.economy

import net.bestia.zone.geometry.CellSet
import net.bestia.zone.geometry.CellStore
import org.springframework.stereotype.Component

/**
 * Writes the town books when this node gives ground away. The node that gets a town's centre keeps its books
 * from then on. It goes on from the copy it holds, so the copy has to be as the books are now.
 */
@Component
class TownBooksLeaveWithTheGround(
  private val economy: SettlementEconomyService,
  private val treasuries: SettlementTreasuries,
) : CellStore {

  override fun unload(cells: CellSet) {
    economy.flush()
    treasuries.flush()
  }
}
