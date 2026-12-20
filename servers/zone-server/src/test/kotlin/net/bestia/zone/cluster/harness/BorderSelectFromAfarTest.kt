package net.bestia.zone.cluster.harness

import net.bestia.protocol.EnvelopeProto.Envelope
import net.bestia.protocol.SelectActiveEntityProto.SelectActiveEntity
import net.bestia.protocol.SelectMasterProto.SelectMasterCMSG
import net.bestia.zone.cluster.handoff.MasterOrderTaker
import net.bestia.zone.cluster.harness.PlayerAtTheBorder.Companion.WAIT
import net.bestia.zone.identity.ecs.ActivePlayer
import net.bestia.zone.session.ClientInbound
import net.bestia.zone.session.ConnectionInfoService
import net.bestia.zone.util.EntityId
import org.awaitility.Awaitility.await
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.BeforeAll
import org.junit.jupiter.api.TestInstance
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * A player selects its master on the east node while the master still stands in the world of the west node,
 * with no session on any node.
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class BorderSelectFromAfarTest {

  private lateinit var world: SplitWorld
  private lateinit var player: PlayerAtTheBorder
  private var masterId = 0L
  private var master: EntityId = 0L

  @BeforeAll
  fun start() {
    world = SplitWorld()
    player = PlayerAtTheBorder(world)
    master = player.masterEntityId()
    val west = sessionsOf(world.west)
    masterId = west.getMasterId(player.accountId)
    val bestia = west.getOwnedEntitiesByMaster(player.accountId, masterId).first().entityId
    player.putAcrossTheBorder(bestia)
    await().atMost(WAIT).until { world.onTick(world.east) { isAlive(bestia) && !isGhost(bestia) } }

    // The session goes east with the bestia and ends there. The master stays in the west, played by nobody.
    send(Envelope.newBuilder().setSelectActiveEntity(SelectActiveEntity.newBuilder().setEntityId(bestia)))
    await().atMost(WAIT).until { sessionsOf(world.east).hasActiveSession(player.accountId) }
    world.east.bean<MasterOrderTaker>().playIsOver(player.accountId)
    await().atMost(WAIT).until { !sessionsOf(world.east).hasActiveSession(player.accountId) }
  }

  @AfterAll
  fun stop() {
    world.close()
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

  private fun send(envelope: Envelope.Builder) {
    world.west.bean<ClientInbound>().received(player.accountId, envelope.build())
  }

  private fun sessionsOf(node: ZoneNode): ConnectionInfoService {
    return node.bean<ConnectionInfoService>()
  }
}
