package net.bestia.zone.cluster.harness

import net.bestia.account.Authority
import net.bestia.bnet.proto.EnvelopeProto.Envelope
import net.bestia.bnet.proto.SelectMasterProto.SelectMasterCMSG
import net.bestia.zone.cluster.relay.HeldClients
import net.bestia.zone.cluster.relay.WorldHoldSMSG
import net.bestia.zone.mocks.GameClientMockFactory.MockConnectionAdapter
import net.bestia.zone.scenarios.ScenarioDataSetup
import net.bestia.zone.session.ClientInbound
import net.bestia.zone.session.ConnectionInfoService
import org.awaitility.Awaitility.await
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.BeforeAll
import org.junit.jupiter.api.MethodOrderer
import org.junit.jupiter.api.Order
import org.junit.jupiter.api.TestInstance
import org.junit.jupiter.api.TestMethodOrder
import java.time.Duration
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The node that simulates goes away while a client plays on it through the other node. */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
@TestMethodOrder(MethodOrderer.OrderAnnotation::class)
class HeldOnLostSimTest {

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

  private val held: HeldClients
    get() {
      return nodes.gateway.bean()
    }

  @BeforeAll
  fun start() {
    nodes = TwoNodes(gatewayProperties = listOf("zone.cluster.hold-time=2s"))

    val player = nodes.sim.bean<ScenarioDataSetup.TestFixture>().account1
    accountId = player.account.id
    masterId = player.masterIds.first()

    clientSide.createdClientBuffer[accountId] = CopyOnWriteArrayList()
    socket.connected(accountId, Authority.entries.toSet())
    socket.received(accountId, selectMaster())
    await().atMost(WAIT).until { nodes.sim.bean<ConnectionInfoService>().activeMasterIdOf(accountId) == masterId }
  }

  @AfterAll
  fun stop() {
    nodes.close()
  }

  private fun selectMaster(): Envelope {
    return Envelope.newBuilder().setSelectMaster(SelectMasterCMSG.newBuilder().setMasterId(masterId)).build()
  }

  @Test
  @Order(1)
  fun `the client keeps its connection and is told to wait`() {
    nodes.sim.context.close()

    await().atMost(WAIT).until { held.isHeld(accountId) }
    assertTrue(WorldHoldSMSG(held = true) in clientSide.createdClientBuffer.getValue(accountId))
    assertNull(clientSide.disconnectReasons[accountId])
  }

  @Test
  @Order(2)
  fun `what a held client sends is dropped and does not end the hold`() {
    socket.received(accountId, selectMaster())

    assertTrue(held.isHeld(accountId))
    assertNull(clientSide.disconnectReasons[accountId])
  }

  @Test
  @Order(3)
  fun `a hold that lasts too long ends with the connection`() {
    await().atMost(WAIT).until {
      held.endHolds()
      clientSide.disconnectReasons[accountId] != null
    }

    assertEquals("SERVER_NOT_READY", clientSide.disconnectReasons[accountId])
    assertFalse(held.isHeld(accountId))
  }

  private companion object {
    val WAIT: Duration = Duration.ofSeconds(15)
  }
}
