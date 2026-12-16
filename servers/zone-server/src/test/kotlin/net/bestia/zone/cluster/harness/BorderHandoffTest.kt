package net.bestia.zone.cluster.harness

import net.bestia.zone.battle.ecs.status.Health
import net.bestia.zone.cluster.harness.PlayerAtTheBorder.Companion.WAIT
import net.bestia.zone.ecs.core.World
import net.bestia.zone.movement.ecs.Position
import net.bestia.zone.persistence.EntityEpoch
import net.bestia.zone.util.EntityId
import net.bestia.zone.world.stream.ChunkEntityVisibility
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
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** A bestia of the west node walks over the border: the east node simulates it from then on. */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
@TestMethodOrder(MethodOrderer.OrderAnnotation::class)
class BorderHandoffTest {

  private lateinit var world: SplitWorld
  private lateinit var player: PlayerAtTheBorder
  private var walker: EntityId = 0L

  @BeforeAll
  fun start() {
    world = SplitWorld()
    player = PlayerAtTheBorder(world)
  }

  @AfterAll
  fun stop() {
    world.close()
  }

  @Test
  @Order(1)
  fun `a bestia that steps over the border lives on the east node and is a ghost in the west`() {
    walker = player.spawnBlobWestOfTheBorder()
    inTheWest { get(walker, Health::class)!!.current = 3 }

    val there = player.putAcrossTheBorder(walker)

    await().atMost(WAIT).until { inTheEast { isAlive(walker) && !isGhost(walker) } }
    await().atMost(WAIT).until { inTheWest { isGhost(walker) } }
    assertEquals(there.x to there.y, inTheEast { get(walker, Position::class)!!.let { it.x to it.y } })
    assertTrue(inTheEast { get(walker, Health::class)!!.let { it.current < it.max } }, "it came with its wounds")
    assertEquals(1L, inTheEast { EntityEpoch.of(this, walker) })
  }

  @Test
  @Order(2)
  fun `a player who saw it on both sides is never told it vanished`() {
    player.standAtTheBorder()
    val watched = player.spawnBlobWestOfTheBorder()
    val standsIn = inTheWest { world.west.bean<ChunkEntityVisibility>().chunkHolding(watched)!! }
    player.askFor(setOf(standsIn, player.chunkAcrossTheBorder()))
    await().atMost(WAIT).until { player.holds(standsIn) && player.watchedInTheEast() > 0 }

    player.walkAcrossTheBorder(watched)
    await().atMost(WAIT).until { inTheEast { isAlive(watched) && !isGhost(watched) } }
    // The east node shows it now: a change there reaches the player.
    inTheEast { get(watched, Health::class)!!.current = 2 }
    await().atMost(WAIT).until { player.wasToldHealthOf(watched, 2) }

    assertFalse(player.wasToldItVanished(watched))
  }

  @Test
  @Order(3)
  fun `it comes back the same way`() {
    val back = player.putWestOfTheBorder(walker, from = world.east)

    await().atMost(WAIT).until { inTheWest { isAlive(walker) && !isGhost(walker) } }
    assertEquals(back.x to back.y, inTheWest { get(walker, Position::class)!!.let { it.x to it.y } })
    assertEquals(2L, inTheWest { EntityEpoch.of(this, walker) })
    assertTrue(inTheEast { !isAlive(walker) || isGhost(walker) })
  }

  @Test
  @Order(4)
  fun `it waits in the west while the east node is away and goes over when that node is back`() {
    val waiting = player.spawnBlobWestOfTheBorder()
    world.stopEast()

    player.putAcrossTheBorder(waiting)

    await().during(Duration.ofSeconds(1)).atMost(WAIT).until { inTheWest { isAlive(waiting) && !isGhost(waiting) } }
    world.startEast()
    await().atMost(RESTART_WAIT).until { inTheEast { isAlive(waiting) && !isGhost(waiting) } }
  }

  private companion object {
    val RESTART_WAIT: Duration = Duration.ofSeconds(60)
  }

  private fun <T> inTheWest(read: World.() -> T): T {
    return world.onTick(world.west, read)
  }

  private fun <T> inTheEast(read: World.() -> T): T {
    return world.onTick(world.east, read)
  }
}
