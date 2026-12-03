package net.bestia.zone.economy

import org.springframework.stereotype.Component
import kotlin.math.floor

/**
 * How much of a bar's gold the Minting skill recovers as coin.
 *
 * A recovery rate and never a multiplier: a multiplier would strike coin the ground never held.
 */
@Component
class MintYield(private val config: EconomyConfig) {

  fun coinsFrom(goldValue: Int, mintingLevel: Int): Int {
    val recovered = config.mint.recoveryBase + config.mint.recoveryPerLevel * mintingLevel

    return floor(goldValue * recovered.coerceIn(0.0, 1.0)).toInt()
  }
}
