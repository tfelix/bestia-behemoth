package net.bestia.zone.cluster.harness

import net.bestia.worldgen.core.ChunkPos
import net.bestia.zone.cluster.harness.PlayerAtTheBorder.Companion.WAIT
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

/** The node that owns the ground across the border goes away and comes back, while a player looks at it. */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
@TestMethodOrder(MethodOrderer.OrderAnnotation::class)
class OwnerRestartTest {

  private lateinit var world: SplitWorld
  private lateinit var player: PlayerAtTheBorder
  private var blob: EntityId = 0L
  private lateinit var blobStoodIn: ChunkPos

  @BeforeAll
  fun start() {
    world = SplitWorld()
    player = PlayerAtTheBorder(world)

    player.standAtTheBorder()
    val (spawned, standsIn) = player.spawnBlobAcrossTheBorder()
    blob = spawned
    blobStoodIn = standsIn
    player.askFor(setOf(blobStoodIn))
    await().atMost(WAIT).until { player.isShown(blob) }
  }

  @AfterAll
  fun stop() {
    world.close()
  }

  @Test
  @Order(1)
  fun `what a lost owner showed leaves the player's screen`() {
    world.stopEast()

    await().atMost(WAIT).until { player.shown.any { frame -> frame.stateBatch.updatesList.any { it.entityId == blob && it.hasVanish() } } }
  }

  @Test
  @Order(2)
  fun `the owner that is back is told what the player holds`() {
    world.startEast()

    await().atMost(WAIT).until { player.watchedInTheEast() > 0 }
  }

  @Test
  @Order(3)
  fun `the owner that is back shows what stands there now`() {
    val framesBefore = player.shown.size
    val (newBlob, standsIn) = player.spawnBlobAcrossTheBorder()
    assertEquals(blobStoodIn, standsIn)

    await().atMost(WAIT).until {
      player.shown.drop(framesBefore).any { frame -> frame.stateBatch.updatesList.any { it.entityId == newBlob && !it.hasVanish() } }
    }
  }
}
