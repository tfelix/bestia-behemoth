package net.bestia.zone.cluster.harness

import net.bestia.account.Authority
import net.bestia.bnet.proto.EnvelopeProto.Envelope
import net.bestia.bnet.proto.SelectMasterProto.SelectMasterCMSG
import net.bestia.zone.cluster.relay.SimNodes
import net.bestia.zone.message.ConnectionTerminator
import net.bestia.zone.message.OutMessageHandler
import net.bestia.zone.mocks.GameClientMockFactory.MockConnectionAdapter
import net.bestia.zone.scenarios.ScenarioDataSetup
import net.bestia.zone.session.ClientInbound
import net.bestia.zone.session.ConnectionInfoService
import net.bestia.zone.session.HttpTicketService
import org.awaitility.Awaitility.await
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.BeforeAll
import org.junit.jupiter.api.MethodOrderer
import org.junit.jupiter.api.Order
import org.junit.jupiter.api.TestInstance
import org.junit.jupiter.api.TestMethodOrder
import java.time.Duration
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/** A client connected to the node that owns no ground plays a master on the node that simulates the world. */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
@TestMethodOrder(MethodOrderer.OrderAnnotation::class)
class RelayedPlayTest {

  private lateinit var nodes: TwoNodes
  private var accountId = 0L
  private var masterId = 0L

  private val socket: ClientInbound
    get() {
      return nodes.gateway.bean()
    }

  private val clientSide: MockConnectionAdapter
    get() {
      return nodes.gateway.bean()
    }

  private val simSessions: ConnectionInfoService
    get() {
      return nodes.sim.bean()
    }

  @BeforeAll
  fun start() {
    nodes = TwoNodes()

    val player = nodes.sim.bean<ScenarioDataSetup.TestFixture>().account1
    accountId = player.account.id
    masterId = player.masterIds.first()
  }

  @AfterAll
  fun stop() {
    nodes.close()
  }

  private fun connectAndSelect() {
    socket.connected(accountId, Authority.entries.toSet())
    socket.received(accountId, Envelope.newBuilder().setSelectMaster(SelectMasterCMSG.newBuilder().setMasterId(masterId)).build())
  }

  @Test
  @Order(1)
  fun `the gateway hands a new connection to the node that simulates the world`() {
    assertEquals(TwoNodes.SIM_NODE_ID, nodes.gateway.bean<SimNodes>().forNewSession())
    assertEquals(TwoNodes.SIM_NODE_ID, nodes.sim.bean<SimNodes>().forNewSession())
  }

  @Test
  @Order(2)
  fun `a master selected through the gateway is played on the other node`() {
    connectAndSelect()

    await().atMost(WAIT).until { simSessions.activeMasterIdOf(accountId) == masterId }
    assertFalse(nodes.gateway.bean<ConnectionInfoService>().hasActiveSession(accountId), "the gateway holds no play state")
  }

  @Test
  @Order(3)
  fun `what the game sends the player arrives at the gateway's socket`() {
    await().atMost(WAIT).until { clientSide.relayed[accountId].orEmpty().isNotEmpty() }

    val cases = clientSide.relayed.getValue(accountId).map { it.messageCase }.toSet()
    assertTrue(cases.size > 1, "a master that enters the world is told more than one kind of thing: $cases")
    assertTrue(nodes.sim.bean<OutMessageHandler>().isConnected(accountId))
  }

  @Test
  @Order(4)
  fun `the web ticket the gateway gave is known where the player plays`() {
    val ticket = nodes.gateway.bean<HttpTicketService>().ticketFor(accountId)

    assertEquals(accountId, nodes.sim.bean<HttpTicketService>().accountFor(ticket))
  }

  @Test
  @Order(5)
  fun `a kick on the node that plays closes the socket on the gateway`() {
    assertTrue(nodes.sim.bean<ConnectionTerminator>().disconnect(accountId, "KICKED"))

    assertEquals("KICKED", clientSide.disconnectReasons[accountId])
  }

  @Test
  @Order(6)
  fun `a client that leaves is taken out of the world on the other node`() {
    socket.disconnected(accountId)

    await().atMost(WAIT).until { !simSessions.hasActiveSession(accountId) }
    assertFalse(nodes.sim.bean<OutMessageHandler>().isConnected(accountId))
  }

  @Test
  @Order(7)
  fun `a login on the node that plays ends the session that came through the gateway`() {
    connectAndSelect()
    await().atMost(WAIT).until { simSessions.activeMasterIdOf(accountId) == masterId }
    clientSide.disconnectReasons.remove(accountId)

    nodes.sim.bean<ClientInbound>().connected(accountId, Authority.entries.toSet())

    assertEquals("OTHER_CONNECTION", clientSide.disconnectReasons[accountId])
    await().atMost(WAIT).until { !simSessions.hasActiveSession(accountId) }
    nodes.sim.bean<ClientInbound>().disconnected(accountId)
  }

  @Test
  @Order(8)
  fun `a gateway that goes away takes its players out of the world`() {
    connectAndSelect()
    await().atMost(WAIT).until { simSessions.activeMasterIdOf(accountId) == masterId }

    nodes.gateway.context.close()

    await().atMost(WAIT).until { !simSessions.hasActiveSession(accountId) }
    assertNotNull(nodes.sim.bean<OutMessageHandler>())
    assertFalse(nodes.sim.bean<OutMessageHandler>().isConnected(accountId))
  }

  private companion object {
    val WAIT: Duration = Duration.ofSeconds(10)
  }
}
