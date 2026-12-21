package net.bestia.zone.cluster.harness

import net.bestia.protocol.EnvelopeProto.Envelope
import net.bestia.protocol.SelectActiveEntityProto.SelectActiveEntity
import net.bestia.zone.cluster.harness.PlayerAtTheBorder.Companion.WAIT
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

/** A player of the west node drives one of its bestias over the border. Its master stays behind. */
@PlaysOnSplitWorld
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
@TestMethodOrder(MethodOrderer.OrderAnnotation::class)
class BorderDrivenBestiaTest {

  private lateinit var world: SplitWorld
  private lateinit var player: PlayerAtTheBorder
  private var master: EntityId = 0L
  private var bestia: EntityId = 0L

  @BeforeAll
  fun start() {
    world = SharedNodes.splitWorld()
    player = PlayerAtTheBorder(world)
    master = player.masterEntityId()
    val west = sessionsOf(world.west)
    bestia = west.getOwnedEntitiesByMaster(player.accountId, west.getMasterId(player.accountId)).first().entityId

    val select = SelectActiveEntity.newBuilder().setEntityId(bestia)
    world.west.bean<ClientInbound>().received(player.accountId, Envelope.newBuilder().setSelectActiveEntity(select).build())
    await().atMost(WAIT).until { west.getActiveEntityId(player.accountId) == bestia }
  }

  @AfterAll
  fun stop() {
    world.giveBack()
  }

  @Test
  @Order(1)
  fun `the session crosses with the bestia the player drives`() {
    player.putAcrossTheBorder(bestia)

    val east = sessionsOf(world.east)
    await().atMost(WAIT).until { east.hasActiveSession(player.accountId) }
    assertEquals(bestia, east.getActiveEntityId(player.accountId))
    assertEquals(true, world.onTick(world.east) { isAlive(bestia) && !isGhost(bestia) })
    assertEquals(false, sessionsOf(world.west).hasActiveSession(player.accountId))
  }

  @Test
  @Order(2)
  fun `the master stays in the world of the west node`() {
    assertEquals(true, world.onTick(world.west) { isAlive(master) && !isGhost(master) })
    assertEquals(master, sessionsOf(world.east).getSelectedMasterEntityId(player.accountId))
  }

  @Test
  @Order(3)
  fun `a master that steps over later crosses alone and the session keeps the bestia`() {
    player.putAcrossTheBorder(master)

    await().atMost(WAIT).until { world.onTick(world.east) { isAlive(master) && !isGhost(master) } }
    assertEquals(bestia, sessionsOf(world.east).getActiveEntityId(player.accountId))
    assertEquals(false, sessionsOf(world.west).hasActiveSession(player.accountId))
  }

  private fun sessionsOf(node: ZoneNode): ConnectionInfoService {
    return node.bean<ConnectionInfoService>()
  }
}
