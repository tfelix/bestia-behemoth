package net.bestia.zone.atonement

import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class AtonementPriceTest {

  @Test
  fun `a master pays a thousand coins per owed point and a bestia of half that level`() {
    assertEquals(AtonementPrice(coins = 70_000, bestiaLevel = 35), AtonementPrice.of(globalHonor = -70, earlierAtonements = 0))
  }

  @Test
  fun `the bestia level is capped at 80`() {
    assertEquals(80, AtonementPrice.of(globalHonor = -300, earlierAtonements = 0).bestiaLevel)
  }

  @Test
  fun `each earlier atonement doubles both, the level up to its cap`() {
    assertEquals(AtonementPrice(coins = 140_000, bestiaLevel = 70), AtonementPrice.of(-70, earlierAtonements = 1))
    assertEquals(AtonementPrice(coins = 280_000, bestiaLevel = 80), AtonementPrice.of(-70, earlierAtonements = 2))
  }

  @Test
  fun `only a master below the persecution threshold may atone`() {
    assertTrue(AtonementPrice.mayAtone(-61))
    assertFalse(AtonementPrice.mayAtone(-60))
  }
}
