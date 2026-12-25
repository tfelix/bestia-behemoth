package net.bestia.api.auth

import io.micrometer.core.instrument.simple.SimpleMeterRegistry
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import net.bestia.api.bus.ZoneClient
import net.bestia.api.metrics.AuthMetrics
import net.bestia.bus.contract.BusReply
import net.bestia.bus.contract.HttpTicket
import net.bestia.bus.contract.ZoneAnswer
import net.bestia.bus.contract.ZoneQuery
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.springframework.http.HttpStatus
import org.springframework.web.server.ResponseStatusException
import kotlin.test.assertEquals
import kotlin.test.assertNull

class TicketOwnersTest {

  private val registry = SimpleMeterRegistry()
  private val zone = mockk<ZoneClient>()
  private val sut = TicketOwners(zone, AuthMetrics(registry), registry)

  @Test
  fun `the question goes to the node of the account the ticket claims`() {
    val ticket = HttpTicket.of(ACCOUNT, "secret")
    every { zone.ask(ACCOUNT, ZoneQuery.WhoseTicket(ticket)) } returns BusReply.ok("c", ZoneAnswer.TicketOwner(ACCOUNT))

    assertEquals(ACCOUNT, sut.accountFor(ticket))
  }

  /** The node holding the connection decides, so a ticket is of whoever that node says. */
  @Test
  fun `the account a ticket claims is not taken for its owner`() {
    val ticket = HttpTicket.of(ACCOUNT, "secret")
    every { zone.ask(ACCOUNT, ZoneQuery.WhoseTicket(ticket)) } returns BusReply.of("c", BusReply.Status.NOT_FOUND)

    assertNull(sut.accountFor(ticket))
  }

  /** The game client takes a 401 as final and shows no map until its next login. */
  @Test
  fun `a busy zone does not make a ticket invalid`() {
    every { zone.ask(any(), any()) } returns BusReply.of("c", BusReply.Status.BUSY)

    val failure = assertThrows<ResponseStatusException> { sut.accountFor(HttpTicket.of(ACCOUNT, "secret")) }

    assertEquals(HttpStatus.SERVICE_UNAVAILABLE, failure.statusCode)
  }

  @Test
  fun `a ticket that claims no account is asked of the default node`() {
    every { zone.ask(any(), any()) } returns BusReply.of("c", BusReply.Status.NOT_FOUND)

    assertNull(sut.accountFor("no-account-in-front"))

    verify { zone.ask(0L, ZoneQuery.WhoseTicket("no-account-in-front")) }
  }

  private companion object {
    const val ACCOUNT = 42L
  }
}
