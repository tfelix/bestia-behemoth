package net.bestia.login.ratelimit

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotEquals
import org.junit.jupiter.api.Test

class ClientNetworkTest {

  @Test
  fun `an IPv4 address counts by itself`() {
    assertEquals("203.0.113.7", ClientNetwork.of("203.0.113.7"))
  }

  @Test
  fun `every address of one IPv6 customer counts as one`() {
    assertEquals(ClientNetwork.of("2001:db8:1:2::1"), ClientNetwork.of("2001:db8:1:2:ffff:abcd:0:9"))
    assertNotEquals(ClientNetwork.of("2001:db8:1:2::1"), ClientNetwork.of("2001:db8:1:3::1"))
  }

  @Test
  fun `an IPv4 address written as IPv6 is the IPv4 address`() {
    assertEquals("203.0.113.7", ClientNetwork.of("::ffff:203.0.113.7"))
  }
}
