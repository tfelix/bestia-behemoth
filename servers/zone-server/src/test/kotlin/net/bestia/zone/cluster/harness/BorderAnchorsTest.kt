package net.bestia.zone.cluster.harness

import net.bestia.zone.ai.ecs.AiAgent
import net.bestia.zone.ai.ecs.AiDetail
import net.bestia.zone.ai.ecs.AiThrottle
import net.bestia.zone.cluster.harness.PlayerAtTheBorder.Companion.WAIT
import net.bestia.zone.movement.ecs.Position
import net.bestia.zone.world.anchor.DistantAnchors
import org.awaitility.Awaitility.await
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.BeforeAll
import org.junit.jupiter.api.MethodOrderer
import org.junit.jupiter.api.Order
import org.junit.jupiter.api.TestInstance
import org.junit.jupiter.api.TestMethodOrder
import kotlin.test.Test
import kotlin.test.assertEquals

/** The east node knows where a player of the west node stands near its ground, and acts on it. */
@PlaysOnSplitWorld
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
@TestMethodOrder(MethodOrderer.OrderAnnotation::class)
class BorderAnchorsTest {

  private lateinit var world: SplitWorld
  private lateinit var player: PlayerAtTheBorder

  @BeforeAll
  fun start() {
    world = SharedNodes.splitWorld()
    player = PlayerAtTheBorder(world)
  }

  @AfterAll
  fun stop() {
    world.giveBack()
  }

  @Test
  @Order(1)
  fun `the east node is told where the player of the west node stands`() {
    player.standAtTheBorder()
    await().atMost(WAIT).until { player.isAtTheBorder() }
    val master = player.masterEntityId()
    val stands = world.onTick(world.west) { get(master, Position::class)!!.toVec3L() }

    await().atMost(WAIT).until { world.onTick(world.east) { stands in world.east.bean<DistantAnchors>().positions() } }
  }

  @Test
  @Order(2)
  fun `a bestia of the east node thinks at full detail next to that player`() {
    val (blob, _) = player.spawnBlobAcrossTheBorder()

    val detail = world.onTick(world.east) { world.east.bean<AiThrottle>().detailOf(this, blob, get(blob, AiAgent::class)!!) }

    assertEquals(AiDetail.FULL, detail)
  }

}
