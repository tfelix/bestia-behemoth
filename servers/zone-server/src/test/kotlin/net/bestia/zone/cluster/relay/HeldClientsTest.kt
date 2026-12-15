package net.bestia.zone.cluster.relay

import io.micrometer.core.instrument.simple.SimpleMeterRegistry
import io.mockk.every
import io.mockk.mockk
import io.mockk.slot
import io.mockk.verify
import net.bestia.account.Authority
import net.bestia.zone.cluster.ClusterConfig
import net.bestia.zone.cluster.link.LinkTopic
import net.bestia.zone.cluster.link.NodeLink
import net.bestia.zone.session.HttpTicketService
import net.bestia.zone.message.ClientSockets
import java.time.Duration
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class HeldClientsTest {

  private val routes = GatewayRoutes()
  private val simNodes = mockk<SimNodes>()
  private val sockets = mockk<ClientSockets>(relaxed = true)
  private val meters = SimpleMeterRegistry()
  private val link = mockk<NodeLink>()
  private val tickets = mockk<HttpTicketService> { every { ticketFor(ACCOUNT) } returns "ticket" }

  private fun held(holdTime: Duration = Duration.ofMinutes(3)): HeldClients {
    return HeldClients(routes, simNodes, sockets, ClusterConfig(holdTime = holdTime), link, tickets, meters)
  }

  @Test
  fun `a held client is told once and has no route any more`() {
    val held = held()
    routes.route(ACCOUNT, SIM)

    held.hold(ACCOUNT, SIM)
    held.hold(ACCOUNT, SIM)

    assertTrue(held.isHeld(ACCOUNT))
    assertNull(routes.simNodeOf(ACCOUNT))
    verify(exactly = 1) { sockets.sendMessage(ACCOUNT, WorldHoldSMSG(held = true)) }
  }

  @Test
  fun `while no node simulates, a young hold stays`() {
    val held = held()
    every { simNodes.forNewSession() } returns null
    held.hold(ACCOUNT, SIM)

    held.endHolds()

    assertTrue(held.isHeld(ACCOUNT))
    verify(exactly = 0) { sockets.disconnect(any(), any()) }
  }

  @Test
  fun `when a node simulates again, the connection is reported to it and the hold ends`() {
    val held = held()
    every { simNodes.forNewSession() } returns SIM
    val sent = slot<ByteArray>()
    every { link.send(SIM, LinkTopic.CLIENT_CONNECTED, capture(sent)) } returns true
    routes.route(ACCOUNT, SIM, setOf(Authority.entries.first()))
    held.hold(ACCOUNT, SIM)

    held.endHolds()

    val report = RelayCodec.connected(sent.captured)
    assertEquals(ACCOUNT, report.accountId)
    assertEquals(setOf(Authority.entries.first()), report.authorities)
    assertEquals("ticket", report.httpTicket)
    assertFalse(held.isHeld(ACCOUNT))
    assertEquals(SIM, routes.simNodeOf(ACCOUNT))
    verify { sockets.sendMessage(ACCOUNT, WorldHoldSMSG(held = false)) }
    verify(exactly = 0) { sockets.disconnect(any(), any()) }
    assertEquals(1.0, meters.counter("zone.relay.holds.ended", "outcome", "resumed").count())
  }

  @Test
  fun `a report the node does not take leaves the client held`() {
    val held = held()
    every { simNodes.forNewSession() } returns SIM
    every { link.send(SIM, LinkTopic.CLIENT_CONNECTED, any()) } returns false
    held.hold(ACCOUNT, SIM)

    held.endHolds()

    assertTrue(held.isHeld(ACCOUNT))
    assertNull(routes.simNodeOf(ACCOUNT))
  }

  @Test
  fun `a client that leaves by itself is held no more`() {
    val held = held()
    held.hold(ACCOUNT, SIM)

    assertEquals(SIM, held.forget(ACCOUNT))
    assertNull(held.forget(ACCOUNT))
  }

  private companion object {
    const val ACCOUNT = 7L
    const val SIM = 21
  }
}
