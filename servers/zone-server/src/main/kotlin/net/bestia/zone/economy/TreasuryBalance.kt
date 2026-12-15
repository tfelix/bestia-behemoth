package net.bestia.zone.economy

import kotlin.math.exp
import kotlin.math.min

/**
 * One game-day of the Treasury Director's rules over every town's treasury and the world reserve.
 *
 * Each rule moves coin between purses, so the reserve plus the treasuries sum to the same before and after. See
 * `docs/server/settlements/economy#the-treasury-director` in bestia-docs.
 */
class TreasuryBalance(private val config: EconomyConfig.Treasuries) {

  /**
   * @param fairShares each town's share of the treasury half of the NPC side
   * @param treasuries what each town holds; updated in place
   * @return the reserve after the day
   */
  fun oneDay(fairShares: DoubleArray, treasuries: DoubleArray, reserve: Double): Double {
    // A world with no town in it: there is nobody to pay, and any share would divide by nothing.
    if (fairShares.sum() <= 0.0) return reserve

    val reserveAfter = settleWithReserve(fairShares, treasuries, reserve)
    evenOut(fairShares, treasuries)

    return reserveAfter
  }

  /** Rule 1: the reserve tops the towns up toward their fair shares, or takes a surplus back. */
  private fun settleWithReserve(fairShares: DoubleArray, treasuries: DoubleArray, reserve: Double): Double {
    val gap = fairShares.sum() - treasuries.sum()

    if (gap > 0.0) {
      val paid = min(reserve, gap * stepOf(config.reserveRefillTauDays))
      spread(paid, fairShares, treasuries)
      return reserve - paid
    }

    // Each town returns the same fraction of what it holds, so none is driven below nothing.
    val held = treasuries.sum()
    val returned = -gap * stepOf(config.reserveDrainTauDays)
    if (held > 0.0) {
      for (i in treasuries.indices) treasuries[i] -= returned * treasuries[i] / held
    }

    return reserve + returned
  }

  /** Rule 2: every town moves part of the way toward the world's ratio of held to fair share. */
  private fun evenOut(fairShares: DoubleArray, treasuries: DoubleArray) {
    val worldRatio = treasuries.sum() / fairShares.sum()
    val step = stepOf(config.balanceTauDays)
    for (i in treasuries.indices) {
      treasuries[i] += (worldRatio * fairShares[i] - treasuries[i]) * step
    }
  }

  private fun spread(coins: Double, fairShares: DoubleArray, treasuries: DoubleArray) {
    val fairTotal = fairShares.sum()
    for (i in treasuries.indices) treasuries[i] += coins * fairShares[i] / fairTotal
  }

  /** The share of a gap one day closes, for an exponential approach with time constant [tauDays]. */
  private fun stepOf(tauDays: Double): Double {
    return 1.0 - exp(-1.0 / tauDays)
  }
}
