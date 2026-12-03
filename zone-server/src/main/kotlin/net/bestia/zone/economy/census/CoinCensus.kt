package net.bestia.zone.economy.census

import io.github.oshai.kotlinlogging.KotlinLogging
import net.bestia.zone.ecs.core.World
import net.bestia.zone.economy.CommodityItems
import net.bestia.zone.economy.EconomyConfig
import net.bestia.zone.economy.TreasuryDirector
import net.bestia.zone.economy.WorldMoneySupply
import net.bestia.zone.economy.WorldReserve
import net.bestia.zone.item.ecs.GroundItemStack
import net.bestia.zone.persistence.AsyncJobExecutor
import org.springframework.stereotype.Component
import kotlin.math.abs

/**
 * Counts every coin and checks I23: the reserve, the town treasuries and the players hold exactly the NPC side's
 * opening coin plus the gold minted out of the ground. Anything else is a leak.
 *
 * The NPC side and the coin on the ground are read on the tick, the players' coin from the database afterwards. A
 * trade still on its way to the database shows as drift for that one count, which is what the tolerance is for.
 */
@Component
class CoinCensus(
  private val queries: PlayerCoinQueries,
  private val commodities: CommodityItems,
  private val money: WorldMoneySupply,
  private val reserve: WorldReserve,
  private val director: TreasuryDirector,
  private val asyncJobExecutor: AsyncJobExecutor,
  private val config: EconomyConfig,
) {

  @Volatile
  private var lastPlayerCoins: Double = 0.0

  @Volatile
  private var lastDrift: Double = 0.0

  /** Coin players hold, as of the last finished count. */
  val playerCoins: Double
    get() {
      return lastPlayerCoins
    }

  /** Coin I23 says should exist and the count did not find, or found too much of; zero when the books agree. */
  val drift: Double
    get() {
      return lastDrift
    }

  /** Tick thread. */
  fun count(world: World) {
    val coinItemId = commodities.coinItemId() ?: return
    val expected = money.npcHoldings + reserve.goldReleased
    val npcSide = reserve.available() + director.townsHold
    val onTheGround = coinsOnTheGround(world, coinItemId)

    asyncJobExecutor.submit(JOB_KEY) {
      val players = queries.coinsHeld(coinItemId) + onTheGround
      lastPlayerCoins = players.toDouble()
      lastDrift = expected - npcSide - players
      warnOnDrift(expected)
    }
  }

  private fun coinsOnTheGround(world: World, coinItemId: Long): Long {
    var coins = 0L
    world.query(GroundItemStack::class).each { id ->
      world.get(id, GroundItemStack::class)?.takeIf { it.itemId == coinItemId }?.let { coins += it.amount }
    }

    return coins
  }

  private fun warnOnDrift(expected: Double) {
    if (abs(lastDrift) <= expected * config.census.driftTolerance) return

    LOG.warn { "Coin census: ${lastDrift.toLong()} coin(s) unaccounted for (players hold ${lastPlayerCoins.toLong()})" }
  }

  private companion object {
    /** One key, so two counts cannot finish out of order. */
    const val JOB_KEY = -0xC015L

    val LOG = KotlinLogging.logger { }
  }
}
