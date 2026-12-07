package net.bestia.zone.postal.courier

import org.junit.jupiter.api.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class RouteLevelTest {

  @Test
  fun `a road up to ten levels above the carrier is fine`() {
    assertTrue(RouteLevel.mayCarry(carrierLevel = 20, dangerLevel = 30))
  }

  @Test
  fun `a road further above is not`() {
    assertFalse(RouteLevel.mayCarry(carrierLevel = 20, dangerLevel = 31))
  }
}
