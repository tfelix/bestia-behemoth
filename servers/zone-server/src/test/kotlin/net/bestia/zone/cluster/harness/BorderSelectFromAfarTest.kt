package net.bestia.zone.cluster.harness

import net.bestia.protocol.EnvelopeProto.Envelope
import net.bestia.protocol.SelectActiveEntityProto.SelectActiveEntity
import net.bestia.protocol.SelectMasterProto.SelectMasterCMSG
import net.bestia.zone.cluster.handoff.MasterOrderTaker
import net.bestia.zone.cluster.harness.PlayerAtTheBorder.Companion.WAIT
import net.bestia.zone.cluster.relay.GatewayRoutes
import net.bestia.zone.identity.ecs.ActivePlayer
import net.bestia.zone.identity.ecs.PartyExpShare
import net.bestia.zone.identity.ecs.PartyMembership
import net.bestia.zone.session.ClientInbound
import net.bestia.zone.session.ConnectionInfoService
import net.bestia.zone.util.EntityId
import org.awaitility.Awaitility.await
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.BeforeAll
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.TestInstance
import java.time.Duration
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * A player selects its master on the east node while the master still stands in the world of the west node,
 * with no session on any node.
 */
@PlaysOnSplitWorld
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class BorderSelectFromAfarTest {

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
  }

  @BeforeEach
  fun leaveTheMasterAlone() {
    // After a test the session is back in the west, and the gateway hears of it a moment later.
    await().atMost(WAIT).until { world.west.bean<GatewayRoutes>().simNodeOf(player.accountId) != SplitWorld.EAST_NODE_ID }
    // The session goes east with the bestia and ends there. The master stays in the west, played by nobody.
    // Asked again, as a player clicks again: a node takes one such select per account in a short time.
    await().atMost(WAIT).pollDelay(Duration.ZERO).pollInterval(SELECT_AGAIN_AFTER).until {
      send(Envelope.newBuilder().setSelectActiveEntity(SelectActiveEntity.newBuilder().setEntityId(bestia)))
      runCatching { await().atMost(SELECT_AGAIN_AFTER).until { sessionsOf(world.east).hasActiveSession(player.accountId) } }.isSuccess
    }
    world.east.bean<MasterOrderTaker>().playIsOver(player.accountId)
    await().atMost(WAIT).until { !sessionsOf(world.east).hasActiveSession(player.accountId) }
  }

  @AfterAll
  fun stop() {
    world.giveBack()
  }

  @Test
  fun `the player plays the master where it stands, and no second one is made`() {
    send(Envelope.newBuilder().setSelectMaster(SelectMasterCMSG.newBuilder().setMasterId(masterId)))

    await().atMost(WAIT).until { sessionsOf(world.west).hasActiveSession(player.accountId) }
    assertEquals(master, sessionsOf(world.west).getActiveEntityId(player.accountId))
    await().atMost(WAIT).until { world.onTick(world.west) { has(master, ActivePlayer::class) } }
    assertEquals(false, sessionsOf(world.east).hasActiveSession(player.accountId))
    assertEquals(false, world.onTick(world.east) { isAlive(master) && !isGhost(master) })
  }

  @Test
  fun `a party the master left while nobody played it is taken off when the player is back`() {
    // What a kick leaves behind while no session plays the master: the database has no party, the body still has.
    val leftParty = PartyMembership(partyId = 7L, members = emptySet(), expShare = PartyExpShare.entries.first())
    world.onTick(world.west) { add(master, leftParty) }

    send(Envelope.newBuilder().setSelectMaster(SelectMasterCMSG.newBuilder().setMasterId(masterId)))

    await().atMost(WAIT).until { sessionsOf(world.west).hasActiveSession(player.accountId) }
    await().atMost(WAIT).until { world.onTick(world.west) { !has(master, PartyMembership::class) } }
  }

  private fun send(envelope: Envelope.Builder) {
    world.west.bean<ClientInbound>().received(player.accountId, envelope.build())
  }

  private fun sessionsOf(node: ZoneNode): ConnectionInfoService {
    return node.bean<ConnectionInfoService>()
  }

  private companion object {
    val SELECT_AGAIN_AFTER: Duration = Duration.ofSeconds(3)
  }
}
