package net.bestia.zone.cluster.harness

import net.bestia.worldgen.core.ChunkPos
import net.bestia.zone.cluster.harness.PlayerAtTheBorder.Companion.WAIT
import net.bestia.zone.cluster.presence.PlayersOfOtherNodes
import net.bestia.zone.util.EntityId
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

/**
 * The node that owns the ground across the border goes away and comes back, while a player looks at it. All that a
 * lost node means for its neighbour is checked here, because each restart takes seconds.
 */
@PlaysOnSplitWorld
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
@TestMethodOrder(MethodOrderer.OrderAnnotation::class)
class OwnerRestartTest {

  private lateinit var world: SplitWorld
  private lateinit var player: PlayerAtTheBorder
  private var blob: EntityId = 0L
  private lateinit var blobStoodIn: ChunkPos
  private lateinit var playedInTheEast: PlayerAtTheBorder
  private var waiting: EntityId = 0L

  @BeforeAll
  fun start() {
    world = SharedNodes.splitWorld()
    player = PlayerAtTheBorder(world)

    player.standAtTheBorder()
    val (spawned, standsIn) = player.spawnBlobAcrossTheBorder()
    blob = spawned
    blobStoodIn = standsIn
    player.askFor(setOf(blobStoodIn))
    await().atMost(WAIT).until { player.isShown(blob) }

    playedInTheEast = PlayerAtTheBorder(world)
    playedInTheEast.putAcrossTheBorder(playedInTheEast.masterEntityId())
    await().atMost(WAIT).until { nodeOfTheOtherPlayer() == SplitWorld.EAST_NODE_ID }
    await().atMost(WAIT).until { world.onTick(world.west) { isGhost(blob) } }
    waiting = player.spawnBlobWestOfTheBorder()
  }

  @AfterAll
  fun stop() {
    world.giveBack()
  }

  @Test
  @Order(1)
  fun `what a lost owner showed leaves the player's screen`() {
    world.stopEast()

    await().atMost(WAIT).until { player.shown.any { frame -> frame.stateBatch.updatesList.any { it.entityId == blob && it.hasVanish() } } }
  }

  @Test
  @Order(2)
  fun `the ghosts and the players of the lost node go with it`() {
    await().atMost(WAIT).until { world.onTick(world.west) { !isAlive(blob) } }
    await().atMost(WAIT).until { nodeOfTheOtherPlayer() == null }
  }

  @Test
  @Order(3)
  fun `a bestia that steps onto the lost node's ground stays in the west`() {
    player.putAcrossTheBorder(waiting)

    await().during(Duration.ofSeconds(1)).atMost(WAIT).until { world.onTick(world.west) { isAlive(waiting) && !isGhost(waiting) } }
  }

  @Test
  @Order(4)
  fun `the owner that is back is told what the player holds`() {
    world.startEast()

    await().atMost(WAIT).until { player.watchedInTheEast() > 0 }
  }

  @Test
  @Order(5)
  fun `the bestia that waited goes over`() {
    await().atMost(WAIT).until { world.onTick(world.east) { isAlive(waiting) && !isGhost(waiting) } }
  }

  @Test
  @Order(6)
  fun `the owner that is back shows what stands there now`() {
    val framesBefore = player.shown.size
    val (newBlob, standsIn) = player.spawnBlobAcrossTheBorder()
    assertEquals(blobStoodIn, standsIn)

    await().atMost(WAIT).until {
      player.shown.drop(framesBefore).any { frame -> frame.stateBatch.updatesList.any { it.entityId == newBlob && !it.hasVanish() } }
    }
  }

  private fun nodeOfTheOtherPlayer(): Int? {
    return world.west.bean<PlayersOfOtherNodes>().nodeOf(playedInTheEast.accountId)
  }
}
