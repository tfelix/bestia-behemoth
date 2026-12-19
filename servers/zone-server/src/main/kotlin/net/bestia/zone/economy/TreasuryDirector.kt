package net.bestia.zone.economy

import net.bestia.zone.cluster.JobLeases
import net.bestia.zone.entity.GameMetrics.CoinSource
import net.bestia.zone.world.time.BestiaClock
import org.springframework.stereotype.Service
import kotlin.math.floor
import kotlin.math.min

/**
 * Runs [TreasuryBalance] once per game-day over every town and the world reserve. Tick thread.
 *
 * A server that was down catches up at most [EconomyStep.MAX_STEP_DAYS] days, like a settlement's ledger.
 */
@Service
class TreasuryDirector(
  private val economy: SettlementEconomyService,
  private val treasuries: SettlementTreasuries,
  private val reserve: WorldReserve,
  private val money: WorldMoneySupply,
  private val clock: BestiaClock,
  config: EconomyConfig,
  private val leases: JobLeases = JobLeases.ALL_HELD,
) {

  private val balance = TreasuryBalance(config.treasuries)

  @Volatile
  private var heldAtLastSnapshot: Double = 0.0

  /** Coin across every town's treasury, as of the last [publishSnapshot]: the scrape is not on the tick thread. */
  val townsHold: Double
    get() {
      return heldAtLastSnapshot
    }

  fun runDue() {
    // One node moves the coin between all towns; two would move it twice.
    if (!leases.holds(JobLeases.DIRECTING)) return

    val today = floor(clock.now().absoluteDay)
    val last = reserve.balancedThroughDay

    if (last == null) {
      reserve.balancedThroughDay = today
      return
    }

    val days = min(today - last, EconomyStep.MAX_STEP_DAYS).toInt()
    if (days <= 0) return

    repeat(days) { balanceOneDay() }
    reserve.balancedThroughDay = today
  }

  fun publishSnapshot() {
    val towns = allTowns()
    heldAtLastSnapshot = towns.sumOf { treasuries.of(it, fairShareOf(it)) }
  }

  private fun balanceOneDay() {
    val towns = allTowns()
    val fairShares = DoubleArray(towns.size) { fairShareOf(towns[it]) }
    val held = DoubleArray(towns.size) { treasuries.of(towns[it], fairShares[it]) }

    val heldBefore = held.copyOf()
    val reserveBefore = reserve.available()
    val reserveAfter = balance.oneDay(fairShares, held, reserveBefore)

    towns.forEachIndexed { i, town ->
      // The difference goes to a town of another node, never the sum: that node may have traded meanwhile.
      if (economy.isOwn(town)) treasuries.set(town, held[i]) else economy.sendCoins(town, held[i] - heldBefore[i])
    }
    reserve.charge(reserveBefore - reserveAfter, CoinSource.SETTLEMENT)
  }

  /** Fallen towns stay in with a fair share of nothing, so the coin they held spreads to the living. */
  private fun allTowns(): List<Int> {
    return (money.economyTowns() + treasuries.towns()).sorted()
  }

  private fun fairShareOf(town: Int): Double {
    return economy.referenceOf(town)?.treasury ?: 0.0
  }
}
