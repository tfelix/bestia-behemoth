package net.bestia.zone.settlement

import org.junit.jupiter.api.Test
import kotlin.test.assertEquals

class TownLevelTest {

  @Test
  fun `a funded town needs its points too`() {
    assertEquals(TownLevel.VILLAGE, TownLevel.reached(TownLevel.TOWN, points = 13.9))
    assertEquals(TownLevel.TOWN, TownLevel.reached(TownLevel.TOWN, points = 14.0))
  }

  @Test
  fun `points beyond the funding do not raise the level`() {
    assertEquals(TownLevel.TOWN, TownLevel.reached(TownLevel.TOWN, points = 40.0))
  }

  @Test
  fun `a funded city that lost points falls back to a town`() {
    assertEquals(TownLevel.TOWN, TownLevel.reached(TownLevel.CITY, points = 20.0))
    assertEquals(TownLevel.CITY, TownLevel.reached(TownLevel.CITY, points = 30.0))
  }
}
