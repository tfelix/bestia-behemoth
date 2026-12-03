package net.bestia.zone.economy

import kotlin.test.Test
import kotlin.test.assertEquals

class TownPriceBandTest {

  private val band = TownPriceBand(EconomyConfig())

  @Test
  fun `a town at its fair share posts its ordinary prices`() {
    assertEquals(TownPriceBand.Wealth.NEUTRAL, band.wealthOf(treasury = 4_000.0, fairShare = 4_000.0))
  }

  @Test
  fun `a rich town charges and pays more, by the square root of its ratio`() {
    val wealth = band.wealthOf(treasury = 7_840.0, fairShare = 4_000.0)

    assertEquals(1.4, wealth.charge, 1e-9)
    assertEquals(1.4, wealth.payout, 1e-9)
  }

  @Test
  fun `a poor town pays less but charges what its shelves say`() {
    val wealth = band.wealthOf(treasury = 2_000.0, fairShare = 4_000.0)

    assertEquals(1.0, wealth.charge)
    assertEquals(0.7071, wealth.payout, 1e-4)
  }

  @Test
  fun `the band holds at both ends`() {
    assertEquals(0.7, band.wealthOf(treasury = 0.0, fairShare = 4_000.0).payout)
    assertEquals(1.4, band.wealthOf(treasury = 1e9, fairShare = 4_000.0).charge)
  }

  @Test
  fun `a town without a fair share is left alone rather than divided by nothing`() {
    assertEquals(TownPriceBand.Wealth.NEUTRAL, band.wealthOf(treasury = 500.0, fairShare = 0.0))
  }
}
