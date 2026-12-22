package net.bestia.zone.cluster.harness

import net.bestia.protocol.EnvelopeProto.Envelope
import net.bestia.protocol.RequestLogoutCmsgProto.RequestLogoutCMSG
import net.bestia.protocol.SelectActiveEntityProto.SelectActiveEntity
import net.bestia.protocol.SelectMasterProto.SelectMasterCMSG
import net.bestia.zone.ai.ecs.PlayerControlled
import net.bestia.zone.cluster.harness.PlayerAtTheBorder.Companion.WAIT
import net.bestia.zone.cluster.relay.GatewayRoutes
import net.bestia.zone.logout.ecs.LogoutIntent
import net.bestia.zone.session.ClientInbound
import net.bestia.zone.session.ConnectionInfoService
import net.bestia.zone.util.EntityId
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

/** A player that drives a bestia on the east node logs out, and later leaves: its master stands on the west node. */
@PlaysOnSplitWorld
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
@TestMethodOrder(MethodOrderer.OrderAnnotation::class)
class BorderLeaveFromAfarTest {

  private lateinit var world: SplitWorld
  private lateinit var player: PlayerAtTheBorder
  private var masterId = 0L
  private var master: EntityId = 0L
  private var bestia: EntityId = 0L

  @BeforeAll
  fun start() {
    world = SharedNodes.splitWorld()
    player = PlayerAtTheBorder(world)
    master = player.masterEntityId()
    val west = sessionsOf(world.west)
    masterId = west.getMasterId(player.accountId)
    bestia = west.getOwnedEntitiesByMaster(player.accountId, masterId).first().entityId
    player.holdStill(bestia)
    player.putAcrossTheBorder(bestia)
    await().atMost(WAIT).until { world.onTick(world.east) { isAlive(bestia) && !isGhost(bestia) } }

    driveTheBestia()
  }

  @AfterAll
  fun stop() {
    world.giveBack()
  }

  @Test
  @Order(1)
  fun `a logout starts the countdown on the master in the west`() {
    send(Envelope.newBuilder().setRequestLogout(RequestLogoutCMSG.getDefaultInstance()))

    await().atMost(WAIT).until { world.onTick(world.west) { has(master, LogoutIntent::class) } }
  }

  @Test
  @Order(2)
  fun `when it ends the master is gone and the east node plays nothing for the account`() {
    await().atMost(COUNTDOWN).until { world.onTick(world.west) { !isAlive(master) } }

    await().atMost(WAIT).until { !sessionsOf(world.east).hasActiveSession(player.accountId) }
    assertEquals(false, world.onTick(world.east) { has(bestia, PlayerControlled::class) })
  }

  @Test
  @Order(3)
  fun `a player that disconnects takes its master out of the west node's world`() {
    send(Envelope.newBuilder().setSelectMaster(SelectMasterCMSG.newBuilder().setMasterId(masterId)))
    await().atMost(WAIT).until { sessionsOf(world.west).hasActiveSession(player.accountId) }
    master = player.masterEntityId()
    driveTheBestia()

    world.west.bean<ClientInbound>().disconnected(player.accountId)

    await().atMost(WAIT).until { world.onTick(world.west) { !isAlive(master) } }
    await().atMost(WAIT).until { !sessionsOf(world.east).hasActiveSession(player.accountId) }
  }

  private fun driveTheBestia() {
    // The node lets an account ask for another node once a second.
    Thread.sleep(1_100)
    send(Envelope.newBuilder().setSelectActiveEntity(SelectActiveEntity.newBuilder().setEntityId(bestia)))
    await().atMost(WAIT).until { sessionsOf(world.east).hasActiveSession(player.accountId) }
    // The harness has no socket that closes, so the west node must know the new node before the player leaves.
    await().atMost(WAIT).until { world.west.bean<GatewayRoutes>().simNodeOf(player.accountId) == SplitWorld.EAST_NODE_ID }
  }

  private fun send(envelope: Envelope.Builder) {
    world.west.bean<ClientInbound>().received(player.accountId, envelope.build())
  }

  private fun sessionsOf(node: ZoneNode): ConnectionInfoService {
    return node.bean<ConnectionInfoService>()
  }

  private companion object {
    val COUNTDOWN: Duration = Duration.ofSeconds(45)
  }
}
