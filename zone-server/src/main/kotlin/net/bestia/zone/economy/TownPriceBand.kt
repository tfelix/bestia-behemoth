package net.bestia.zone.economy

import org.springframework.stereotype.Component
import kotlin.math.max
import kotlin.math.pow

/**
 * How a town's prices follow its treasury. A rich town charges more and pays more. A poor town pays less, which
 * protects the last of its coin, but does not sell cheaper: its shelves alone decide what it charges, so a shortage
 * stays as dear as it is.
 */
@Component
class TownPriceBand(config: EconomyConfig) {

  private val band = config.priceBand

  /** What scales the price a town charges, and the price it pays. */
  data class Wealth(val charge: Double, val payout: Double) {
    companion object {
      val NEUTRAL = Wealth(charge = 1.0, payout = 1.0)
    }
  }

  fun wealthOf(treasury: Double, fairShare: Double): Wealth {
    if (fairShare <= 0.0) return Wealth.NEUTRAL

    val ratio = max(0.0, treasury) / fairShare
    val multiplier = ratio.pow(band.exponent).coerceIn(band.min, band.max)

    return Wealth(charge = max(1.0, multiplier), payout = multiplier)
  }
}
