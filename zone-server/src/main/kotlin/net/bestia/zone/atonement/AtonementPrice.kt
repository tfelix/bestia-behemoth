package net.bestia.zone.atonement

import kotlin.math.min

/**
 * What one atonement costs: coins for every owed point of honor, and one bestia of at least [bestiaLevel]. Each
 * earlier atonement of the master in this world doubles both, the level up to [MAX_BESTIA_LEVEL].
 */
data class AtonementPrice(val coins: Long, val bestiaLevel: Int) {

  companion object {
    /** Global honor below this is the persecution threshold: only such a master may atone. */
    const val PERSECUTION_BELOW = -60

    const val COINS_PER_POINT = 1_000L
    const val MAX_BESTIA_LEVEL = 80

    /** Doubling past this many atonements would overflow the coins, and nobody pays that anyway. */
    private const val MAX_DOUBLINGS = 30

    fun of(globalHonor: Int, earlierAtonements: Int): AtonementPrice {
      val owed = -globalHonor.toLong()
      val factor = 1L shl earlierAtonements.coerceIn(0, MAX_DOUBLINGS)
      val level = min(owed / 2, MAX_BESTIA_LEVEL.toLong()) * factor

      return AtonementPrice(
        coins = COINS_PER_POINT * owed * factor,
        bestiaLevel = level.coerceAtMost(MAX_BESTIA_LEVEL.toLong()).toInt()
      )
    }

    fun mayAtone(globalHonor: Int): Boolean {
      return globalHonor < PERSECUTION_BELOW
    }
  }
}
