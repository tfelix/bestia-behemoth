package net.bestia.bus.contract

import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class HttpTicketTest {

  @Test
  fun `a ticket names the account it was minted for`() {
    assertEquals(42L, HttpTicket.claimedAccount(HttpTicket.of(42L, "3f2c9a1e-8d7b")))
  }

  @Test
  fun `a ticket without an account in front claims none`() {
    assertNull(HttpTicket.claimedAccount("3f2c9a1e-8d7b"))
    assertNull(HttpTicket.claimedAccount("someone.3f2c9a1e"))
    assertNull(HttpTicket.claimedAccount("-5.3f2c9a1e"))
    assertNull(HttpTicket.claimedAccount(""))
  }
}
