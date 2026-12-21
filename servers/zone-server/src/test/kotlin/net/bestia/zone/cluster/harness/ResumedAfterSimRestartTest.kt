package net.bestia.zone.cluster.harness

import net.bestia.account.Authority
import net.bestia.protocol.EnvelopeProto.Envelope
import net.bestia.protocol.SelectMasterProto.SelectMasterCMSG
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
import kotlin.test.assertFalse
import kotlin.test.assertNull

/** The node that simulates restarts while a client plays on it through the other node. */
@PlaysOnTwoNodes
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
@TestMethodOrder(MethodOrderer.OrderAnnotation::class)
class ResumedAfterSimRestartTest {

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
    nodes = SharedNodes.twoNodes()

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
    socket.disconnected(accountId)
    await().atMost(WAIT).until { !nodes.sim.bean<ConnectionInfoService>().hasActiveSession(accountId) }
  }

  private fun selectMaster(): Envelope {
    return Envelope.newBuilder().setSelectMaster(SelectMasterCMSG.newBuilder().setMasterId(masterId)).build()
  }

  @Test
  @Order(1)
  fun `the client keeps its socket over the restart and is let into the world again`() {
    nodes.restartSim()

    await().atMost(WAIT).until {
      held.endHolds()
      WorldHoldSMSG(held = false) in clientSide.createdClientBuffer.getValue(accountId)
    }
    assertFalse(held.isHeld(accountId))
    assertNull(clientSide.disconnectReasons[accountId])
  }

  @Test
  @Order(2)
  fun `the same master enters the world of the restarted node`() {
    socket.received(accountId, selectMaster())

    await().atMost(WAIT).until { nodes.sim.bean<ConnectionInfoService>().activeMasterIdOf(accountId) == masterId }
  }

  private companion object {
    val WAIT: Duration = Duration.ofSeconds(30)
  }
}
