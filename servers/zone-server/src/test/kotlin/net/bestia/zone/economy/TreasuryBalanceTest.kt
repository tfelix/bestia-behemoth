package net.bestia.zone.economy

import kotlin.math.abs
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class TreasuryBalanceTest {

  private val balance = TreasuryBalance(EconomyConfig.Treasuries())

  @Test
  fun `a day moves coin and never makes or destroys any`() {
    val random = Random(0xBA1)
    repeat(200) {
      val fair = DoubleArray(18) { random.nextDouble(1e4, 1e7) }
      val held = DoubleArray(18) { fair[it] * random.nextDouble(0.0, 3.0) }
      val reserve = random.nextDouble(0.0, 1e8)
      val before = held.sum() + reserve

      val reserveAfter = balance.oneDay(fair, held, reserve)

      assertTrue(abs(held.sum() + reserveAfter - before) < before * 1e-12, "a day changed the NPC side's total")
      assertTrue(held.all { it >= 0.0 } && reserveAfter >= 0.0, "a day drove a purse below nothing")
    }
  }

  @Test
  fun `a drained world is refilled from the reserve, as far as it holds`() {
    val fair = doubleArrayOf(1_000.0, 3_000.0)
    val held = doubleArrayOf(0.0, 0.0)

    val reserveAfter = balance.oneDay(fair, held, reserve = 10.0)

    assertEquals(0.0, reserveAfter, "the reserve paid less than it could while the towns were short")
    assertEquals(10.0, held.sum(), 1e-9)
  }

  @Test
  fun `a surplus goes back to the reserve`() {
    val fair = doubleArrayOf(1_000.0, 1_000.0)
    val held = doubleArrayOf(4_000.0, 2_000.0)

    val reserveAfter = balance.oneDay(fair, held, reserve = 0.0)

    assertTrue(reserveAfter > 0.0, "a world holding three times its fair share kept all of it")
  }

  @Test
  fun `a rich town passes coin to a poor one`() {
    val fair = doubleArrayOf(1_000.0, 1_000.0)
    val held = doubleArrayOf(1_500.0, 500.0)

    balance.oneDay(fair, held, reserve = 0.0)

    assertTrue(held[0] < 1_500.0 && held[1] > 500.0, "the towns did not move toward each other: ${held.toList()}")
  }

  @Test
  fun `half a gap between two towns closes in about three weeks of game-days`() {
    val fair = doubleArrayOf(1_000.0, 1_000.0)
    val held = doubleArrayOf(1_500.0, 500.0)

    repeat(21) { balance.oneDay(fair, held, reserve = 0.0) }

    val gap = held[0] - held[1]
    assertTrue(gap in 400.0..600.0, "after 21 days the gap was $gap of 1000")
  }

  @Test
  fun `a world with no towns leaves the reserve alone`() {
    assertEquals(5.0, balance.oneDay(DoubleArray(0), DoubleArray(0), reserve = 5.0))
  }
}
