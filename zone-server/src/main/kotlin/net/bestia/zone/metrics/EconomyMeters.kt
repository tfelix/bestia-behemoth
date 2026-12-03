package net.bestia.zone.metrics

import io.micrometer.core.instrument.Gauge
import io.micrometer.core.instrument.MeterRegistry
import io.micrometer.core.instrument.binder.MeterBinder
import net.bestia.zone.economy.SettlementEconomyService
import net.bestia.zone.economy.TreasuryDirector
import net.bestia.zone.economy.WorldReserve
import net.bestia.zone.economy.census.CoinCensus
import org.springframework.stereotype.Component

/**
 * Where the world's coin is, read when scraped. `GameMetrics` counts coin moving; this says how much each
 * holder has, which is what shows a town hoarding or the reserve running dry. The players' share is the last coin
 * census, so a leak shows as drift instead of hiding in it.
 */
@Component
class EconomyMeters(
  private val reserve: WorldReserve,
  private val settlements: SettlementEconomyService,
  private val director: TreasuryDirector,
  private val census: CoinCensus,
) : MeterBinder {

  override fun bindTo(registry: MeterRegistry) {
    held(registry, "reserve") { reserve.available() }
    held(registry, "settlements") { director.townsHold }
    held(registry, "players") { census.playerCoins }

    Gauge.builder("zone.economy.coin.drift") { census.drift }
      .description("Coin I23 says should exist that the last census did not find; zero when the books agree")
      .register(registry)

    Gauge.builder("zone.economy.gold.released") { reserve.goldReleased }
      .description("Coins' worth of gold minting has taken out of the ground")
      .register(registry)

    Gauge.builder("zone.economy.settlements.disturbed", settlements) { it.disturbedSettlements.toDouble() }
      .description("Settlements whose stock or price is away from their reference")
      .register(registry)
  }

  private fun held(registry: MeterRegistry, holder: String, value: () -> Double) {
    Gauge.builder("zone.economy.coin.held") { value() }
      .tag("holder", holder)
      .description("Coin held by the world reserve, the settlement treasuries, and the players (last census)")
      .register(registry)
  }
}
