package net.bestia.zone.cluster.harness

import net.bestia.zone.battle.ecs.status.Health
import net.bestia.zone.cluster.harness.PlayerAtTheBorder.Companion.WAIT
import net.bestia.zone.cluster.relay.GatewayRoutes
import net.bestia.zone.cluster.relay.RemoteSessions
import net.bestia.zone.ecs.core.World
import net.bestia.zone.session.ConnectionInfoService
import net.bestia.zone.util.EntityId
import net.bestia.zone.world.stream.ChunkEntityVisibility
import org.awaitility.Awaitility.await
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.BeforeAll
import org.junit.jupiter.api.MethodOrderer
import org.junit.jupiter.api.Order
import org.junit.jupiter.api.TestInstance
import org.junit.jupiter.api.TestMethodOrder
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull

/** A player of the west node walks its master over the border and back, on the connection it has. */
@PlaysOnSplitWorld
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
@TestMethodOrder(MethodOrderer.OrderAnnotation::class)
class PlayerHandoffTest {

  private lateinit var world: SplitWorld
  private lateinit var player: PlayerAtTheBorder
  private var master: EntityId = 0L

  @BeforeAll
  fun start() {
    world = SharedNodes.splitWorld()
    player = PlayerAtTheBorder(world)
    master = player.masterEntityId()
  }

  @AfterAll
  fun stop() {
    world.giveBack()
  }

  @Test
  @Order(1)
  fun `a master that walks over the border is played on the east node`() {
    player.standAtTheBorder()
    await().atMost(WAIT).until { player.isAtTheBorder() }
    val standsIn = inTheWest { world.west.bean<ChunkEntityVisibility>().chunkHolding(master)!! }
    player.askFor(setOf(standsIn, player.chunkAcrossTheBorder()))
    await().atMost(WAIT).until { player.holds(standsIn) && player.watchedInTheEast() > 0 }

    player.walkAcrossTheBorder(master)

    await().atMost(WAIT).until { sessionsOf(world.east).hasActiveSession(player.accountId) }
    assertEquals(master, sessionsOf(world.east).getSelectedMasterEntityId(player.accountId))
    assertEquals(true, inTheEast { isAlive(master) && !isGhost(master) })
    assertFalse(sessionsOf(world.west).hasActiveSession(player.accountId))
    await().atMost(WAIT).until { world.west.bean<GatewayRoutes>().simNodeOf(player.accountId) == SplitWorld.EAST_NODE_ID }
    assertEquals(SplitWorld.WEST_NODE_ID, world.east.bean<RemoteSessions>().gatewayOf(player.accountId)?.nodeId)
  }

  @Test
  @Order(2)
  fun `the client was not told to wait and did not see its master vanish`() {
    assertFalse(player.wasToldToHold())
    assertFalse(player.wasToldItVanished(master))
  }

  @Test
  @Order(3)
  fun `what the east node does to the master reaches the client`() {
    inTheEast { get(master, Health::class)!!.current = 2 }

    await().atMost(WAIT).until { player.wasToldHealthOf(master, 2) }
  }

  @Test
  @Order(4)
  fun `what the client sends reaches the east node`() {
    val before = player.chunksSentByAnotherNode()

    player.askAgainFor(player.chunkAcrossTheBorder())

    await().atMost(WAIT).until { player.chunksSentByAnotherNode() > before }
  }

  @Test
  @Order(5)
  fun `it walks back and is played in the west again`() {
    player.walkBackOverTheBorder(master)

    await().atMost(WAIT).until { sessionsOf(world.west).hasActiveSession(player.accountId) }
    assertEquals(true, inTheWest { isAlive(master) && !isGhost(master) })
    assertFalse(sessionsOf(world.east).hasActiveSession(player.accountId))
    await().atMost(WAIT).until { world.west.bean<GatewayRoutes>().simNodeOf(player.accountId) == null }
    assertNull(world.east.bean<RemoteSessions>().gatewayOf(player.accountId))
    assertFalse(player.wasToldToHold())
    assertFalse(player.wasToldItVanished(master))
  }

  private fun sessionsOf(node: ZoneNode): ConnectionInfoService {
    return node.bean<ConnectionInfoService>()
  }

  private fun <T> inTheWest(read: World.() -> T): T {
    return world.onTick(world.west, read)
  }

  private fun <T> inTheEast(read: World.() -> T): T {
    return world.onTick(world.east, read)
  }
}
