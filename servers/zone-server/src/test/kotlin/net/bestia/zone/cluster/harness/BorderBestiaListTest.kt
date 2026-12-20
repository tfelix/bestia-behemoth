package net.bestia.zone.cluster.harness

import net.bestia.protocol.EnvelopeProto.Envelope
import net.bestia.protocol.GetSelfProto.GetSelfCMSG
import net.bestia.zone.cluster.harness.PlayerAtTheBorder.Companion.WAIT
import net.bestia.zone.session.ClientInbound
import net.bestia.zone.session.ConnectionInfoService
import net.bestia.zone.util.EntityId
import org.awaitility.Awaitility.await
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.BeforeAll
import org.junit.jupiter.api.TestInstance
import kotlin.test.Test
import kotlin.test.assertEquals

/** A master that walked to the east node and left its bestias on the west node. */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class BorderBestiaListTest {

  private lateinit var world: SplitWorld
  private lateinit var player: PlayerAtTheBorder
  private lateinit var leftBehind: Set<EntityId>

  @BeforeAll
  fun start() {
    world = SplitWorld()
    player = PlayerAtTheBorder(world)
    val west = world.west.bean<ConnectionInfoService>()
    leftBehind = west.getOwnedEntitiesByMaster(player.accountId, west.getMasterId(player.accountId)).mapTo(HashSet()) { it.entityId }
    check(leftBehind.isNotEmpty()) { "The master of the fixture has bestias on the west node" }

    player.putAcrossTheBorder(player.masterEntityId())
    await().atMost(WAIT).until { world.east.bean<ConnectionInfoService>().hasActiveSession(player.accountId) }
  }

  @AfterAll
  fun stop() {
    world.close()
  }

  @Test
  fun `the east node's session holds none of them, and the list names them all`() {
    val east = world.east.bean<ConnectionInfoService>()
    assertEquals(emptySet(), east.getOwnedEntitiesByMaster(player.accountId, east.getMasterId(player.accountId)))

    world.west.bean<ClientInbound>().received(player.accountId, Envelope.newBuilder().setGetSelf(GetSelfCMSG.getDefaultInstance()).build())

    await().atMost(WAIT).until { listed().isNotEmpty() }
    assertEquals(leftBehind, listed())
  }

  private fun listed(): Set<EntityId> {
    val self = player.shown.lastOrNull { it.hasSelf() } ?: return emptySet()

    return self.self.availableBestiasList.mapTo(HashSet()) { it.entityId }
  }
}
