package net.bestia.zone.cluster.relay

import io.micrometer.core.instrument.simple.SimpleMeterRegistry
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import net.bestia.zone.cluster.ClusterConfig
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

  private fun held(holdTime: Duration = Duration.ofMinutes(3)): HeldClients {
    return HeldClients(routes, simNodes, sockets, ClusterConfig(holdTime = holdTime), meters)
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
  fun `when a node simulates again, the client is sent to reconnect`() {
    val held = held()
    every { simNodes.forNewSession() } returns SIM
    held.hold(ACCOUNT, SIM)

    held.endHolds()

    assertFalse(held.isHeld(ACCOUNT))
    verify { sockets.disconnect(ACCOUNT, HeldClients.RECONNECT) }
    assertTrue(routes.wasDropped(ACCOUNT), "the socket's own goodbye must report nothing")
    assertEquals(1.0, meters.counter("zone.relay.holds.ended", "outcome", "reconnect").count())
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
