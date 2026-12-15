package net.bestia.zone.cards.match

import kotlin.math.pow
import kotlin.math.roundToInt

/** The chess rating: a win over a stronger master gains more than a win over a weaker one. */
object Elo {

  const val START = 1000
  const val K = 32

  /** [score] is 1 for a win, 0.5 for a draw and 0 for a loss. */
  fun next(rating: Int, opponentRating: Int, score: Double): Int {
    val expected = 1.0 / (1.0 + 10.0.pow((opponentRating - rating) / 400.0))
    return rating + (K * (score - expected)).roundToInt()
  }
}
