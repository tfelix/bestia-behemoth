package net.bestia.zone.cluster.harness

import net.bestia.protocol.EnvelopeProto.Envelope
import net.bestia.protocol.GetSelfProto.GetSelfCMSG
import net.bestia.zone.cluster.harness.PlayerAtTheBorder.Companion.WAIT
import net.bestia.zone.cluster.presence.PlayersOfOtherNodes
import net.bestia.zone.master.bestia.OwnedBestiasPublisher
import net.bestia.zone.master.bestia.PlayerBestiaCreateOperation
import net.bestia.zone.master.bestia.PlayerBestiaCreateOperation.PlayerBestiaCreateData
import net.bestia.zone.session.ClientInbound
import net.bestia.zone.session.ConnectionInfoService
import net.bestia.zone.util.EntityId
import org.awaitility.Awaitility.await
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.BeforeAll
import org.junit.jupiter.api.MethodOrderer
import org.junit.jupiter.api.Order
import org.junit.jupiter.api.TestMethodOrder
import org.junit.jupiter.api.TestInstance
import kotlin.test.Test
import kotlin.test.assertEquals

/** A master that walked to the east node and left its bestias on the west node. */
@PlaysOnSplitWorld
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
@TestMethodOrder(MethodOrderer.OrderAnnotation::class)
class BorderBestiaListTest {

  private lateinit var world: SplitWorld
  private lateinit var player: PlayerAtTheBorder
  private lateinit var leftBehind: Set<EntityId>

  @BeforeAll
  fun start() {
    world = SharedNodes.splitWorld()
    player = PlayerAtTheBorder(world)
    val west = world.west.bean<ConnectionInfoService>()
    leftBehind = west.getOwnedEntitiesByMaster(player.accountId, west.getMasterId(player.accountId)).mapTo(HashSet()) { it.entityId }
    check(leftBehind.isNotEmpty()) { "The master of the fixture has bestias on the west node" }

    player.putAcrossTheBorder(player.masterEntityId())
    await().atMost(WAIT).until { world.east.bean<ConnectionInfoService>().hasActiveSession(player.accountId) }
  }

  @AfterAll
  fun stop() {
    world.giveBack()
  }

  @Test
  @Order(1)
  fun `the east node's session holds none of them, and the list names them all`() {
    val east = world.east.bean<ConnectionInfoService>()
    assertEquals(emptySet(), east.getOwnedEntitiesByMaster(player.accountId, east.getMasterId(player.accountId)))

    world.west.bean<ClientInbound>().received(player.accountId, Envelope.newBuilder().setGetSelf(GetSelfCMSG.getDefaultInstance()).build())

    await().atMost(WAIT).until { listed().isNotEmpty() }
    assertEquals(leftBehind, listed())
  }

  @Test
  @Order(2)
  fun `a bestia the master gets on the west node is told to its player on the east node`() {
    await().atMost(WAIT).until { world.west.bean<PlayersOfOtherNodes>().nodeOf(player.accountId) == SplitWorld.EAST_NODE_ID }
    val masterId = world.east.bean<ConnectionInfoService>().getMasterId(player.accountId)
    val caught = world.west.bean<PlayerBestiaCreateOperation>()
      .createAndSpawn(masterId, PlayerBestiaCreateData(bestiaIdentifier = "blob", spawnPosition = player.home))

    world.west.bean<OwnedBestiasPublisher>().publish(player.accountId)

    await().atMost(WAIT).until { player.shown.any { told -> told.hasOwnedBestias() && told.ownedBestias.bestiasList.any { it.entityId == caught.entityId } } }
  }

  @Test
  @Order(3)
  fun `back on the west node the session holds the bestias that waited there`() {
    player.putWestOfTheBorder(player.masterEntityId(), from = world.east)
    val west = world.west.bean<ConnectionInfoService>()
    await().atMost(WAIT).until { west.hasActiveSession(player.accountId) }

    val owned = west.getOwnedEntitiesByMaster(player.accountId, west.getMasterId(player.accountId)).map { it.entityId }
    assertEquals(true, owned.containsAll(leftBehind), "the session holds $owned, left behind were $leftBehind")
  }

  private fun listed(): Set<EntityId> {
    val self = player.shown.lastOrNull { it.hasSelf() } ?: return emptySet()

    return self.self.availableBestiasList.mapTo(HashSet()) { it.entityId }
  }
}
