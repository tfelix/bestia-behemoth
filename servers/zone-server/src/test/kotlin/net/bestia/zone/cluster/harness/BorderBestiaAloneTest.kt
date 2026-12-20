package net.bestia.zone.cluster.harness

import net.bestia.protocol.EnvelopeProto.Envelope
import net.bestia.protocol.GetSelfProto.GetSelfCMSG
import net.bestia.protocol.OperationErrorProto.OpError
import net.bestia.protocol.SelectActiveEntityProto.SelectActiveEntity
import net.bestia.zone.cluster.harness.PlayerAtTheBorder.Companion.WAIT
import net.bestia.zone.message.OperationErrorSMSG
import net.bestia.zone.message.SelfSMSG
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
import kotlin.test.Test
import kotlin.test.assertEquals

/** A master that stays on the west node while one of its bestias, which nobody drives, steps onto the east node. */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
@TestMethodOrder(MethodOrderer.OrderAnnotation::class)
class BorderBestiaAloneTest {

  private lateinit var world: SplitWorld
  private lateinit var player: PlayerAtTheBorder
  private var bestia: EntityId = 0L

  @BeforeAll
  fun start() {
    world = SplitWorld()
    player = PlayerAtTheBorder(world)
    bestia = ownedInTheWest().first()
  }

  @AfterAll
  fun stop() {
    world.close()
  }

  @Test
  @Order(1)
  fun `the bestia lives on the east node and the master is still played in the west`() {
    player.putAcrossTheBorder(bestia)

    await().atMost(WAIT).until { world.onTick(world.east) { isAlive(bestia) && !isGhost(bestia) } }
    assertEquals(false, bestia in ownedInTheWest())
    assertEquals(true, world.west.bean<ConnectionInfoService>().hasActiveSession(player.accountId))
  }

  @Test
  @Order(2)
  fun `it stays in the list of its master`() {
    send(Envelope.newBuilder().setGetSelf(GetSelfCMSG.getDefaultInstance()))

    await().atMost(WAIT).until { player.toldByTheWestNode().any { it is SelfSMSG && it.availableBestias.any { listed -> listed.entityId == bestia } } }
  }

  @Test
  @Order(3)
  fun `the player is told why it cannot take it over`() {
    send(Envelope.newBuilder().setSelectActiveEntity(SelectActiveEntity.newBuilder().setEntityId(bestia)))

    await().atMost(WAIT).until { OperationErrorSMSG(OpError.SELECT_BESTIA_TOO_FAR) in player.toldByTheWestNode() }
  }

  @Test
  @Order(4)
  fun `back in the west it is the session's again`() {
    player.putWestOfTheBorder(bestia, from = world.east)

    await().atMost(WAIT).until { bestia in ownedInTheWest() }
  }

  private fun send(envelope: Envelope.Builder) {
    world.west.bean<ClientInbound>().received(player.accountId, envelope.build())
  }

  private fun ownedInTheWest(): Set<EntityId> {
    val sessions = world.west.bean<ConnectionInfoService>()

    return sessions.getOwnedEntitiesByMaster(player.accountId, sessions.getMasterId(player.accountId)).mapTo(HashSet()) { it.entityId }
  }
}
