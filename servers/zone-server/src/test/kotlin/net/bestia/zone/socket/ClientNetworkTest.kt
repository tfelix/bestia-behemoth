package net.bestia.zone.socket

import org.junit.jupiter.api.Test
import java.net.InetAddress
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals

class ClientNetworkTest {

  @Test
  fun `every address of one IPv6 customer counts as one`() {
    assertEquals(networkOf("2001:db8:1:2::1"), networkOf("2001:db8:1:2:ffff::9"))
    assertNotEquals(networkOf("2001:db8:1:2::1"), networkOf("2001:db8:1:3::1"))
  }

  @Test
  fun `an IPv4 address counts for itself`() {
    assertEquals("192.0.2.7", networkOf("192.0.2.7"))
  }

  private fun networkOf(address: String): String {
    return ClientNetwork.of(InetAddress.getByName(address))
  }
}
