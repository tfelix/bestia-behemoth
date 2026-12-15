package net.bestia.zone.boot

import net.bestia.zone.cards.dealer.CardDealerStocks
import net.bestia.zone.cards.dealer.CardDealers
import net.bestia.zone.cluster.OwnedCells
import net.bestia.zone.ecs.core.World
import org.springframework.boot.CommandLineRunner
import org.springframework.core.annotation.Order
import org.springframework.stereotype.Component

/** Raises the card dealers beside the market halls. After the towns (113). */
@Component
@Order(116)
class CardDealerBootRunner(
  private val dealers: CardDealers,
  private val stocks: CardDealerStocks,
  private val ownedCells: OwnedCells,
  private val world: World,
) : CommandLineRunner {

  override fun run(vararg args: String?) {
    stocks.restoreAll()
    dealers.raiseAll(world, ownedCells.current())
  }
}
