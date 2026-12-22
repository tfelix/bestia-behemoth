package net.bestia.zone.session

import net.bestia.bus.contract.HttpTicket
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertNull

/** The ticket's lifetime, which is the whole point of it existing. */
class HttpTicketServiceTest {

  private val service = HttpTicketService()

  @Test
  fun `asking twice gives the same ticket`() {
    val first = service.ticketFor(ACCOUNT)

    assertEquals(first, service.ticketFor(ACCOUNT))
  }

  @Test
  fun `a ticket resolves back to its account`() {
    val ticket = service.ticketFor(ACCOUNT)

    assertEquals(ACCOUNT, service.accountFor(ticket))
  }

  @Test
  fun `a ticket says which account to ask about, and another account in front does not make it valid`() {
    val ticket = service.ticketFor(ACCOUNT)

    assertEquals(ACCOUNT, HttpTicket.claimedAccount(ticket))
    val secret = ticket.substringAfter('.')
    assertNull(service.accountFor(HttpTicket.of(ACCOUNT + 1, secret)))
  }

  @Test
  fun `a ticket nobody was issued resolves to nothing`() {
    assertNull(service.accountFor("not-a-ticket"))
  }

  @Test
  fun `a login gets a new ticket and voids the one before`() {
    val before = service.mint(ACCOUNT)
    val after = service.mint(ACCOUNT)

    assertNotEquals(before, after)
    assertNull(service.accountFor(before))
    assertEquals(ACCOUNT, service.accountFor(after))
    assertEquals(after, service.ticketFor(ACCOUNT))
  }

  @Test
  fun `a forgotten ticket is void, and only that account's`() {
    val mine = service.ticketFor(ACCOUNT)
    val theirs = service.ticketFor(OTHER_ACCOUNT)

    service.forget(OTHER_ACCOUNT)

    assertEquals(ACCOUNT, service.accountFor(mine))
    assertNull(service.accountFor(theirs))
  }

  private companion object {
    const val ACCOUNT = 42L
    const val OTHER_ACCOUNT = 43L
  }
}
