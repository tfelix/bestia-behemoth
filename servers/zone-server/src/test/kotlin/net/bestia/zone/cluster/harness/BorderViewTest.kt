package net.bestia.zone.cluster.harness

import net.bestia.protocol.ChunkDataSMSGProto
import net.bestia.protocol.ChunkProto
import net.bestia.protocol.EnvelopeProto.Envelope
import net.bestia.worldgen.core.ChunkPos
import net.bestia.worldgen.voxel.CarveBrush
import net.bestia.zone.cluster.watch.RemoteWatchers
import net.bestia.zone.movement.ecs.Position
import net.bestia.zone.util.EntityId
import net.bestia.zone.world.stream.ChunkCoords
import net.bestia.zone.world.stream.ChunkService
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
import kotlin.test.assertTrue

/** A player on one node stands at the border and looks into ground another node simulates. */
@PlaysOnSplitWorld
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
@TestMethodOrder(MethodOrderer.OrderAnnotation::class)
class BorderViewTest {

  private lateinit var world: SplitWorld
  private lateinit var player: PlayerAtTheBorder
  private var blob: EntityId = 0L
  private lateinit var dugChunk: ChunkPos

  private val shownToPlayer: List<Envelope>
    get() {
      return player.shown
    }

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
  fun `the owner of a chunk learns that a player of another node holds it`() {
    player.standAtTheBorder()
    val (spawned, blobStandsIn) = player.spawnBlobAcrossTheBorder()
    blob = spawned
    dugChunk = digInTheEast(SMALL_HOLE)

    player.askFor(setOf(blobStandsIn, dugChunk))

    await().atMost(WAIT).until { player.watchedInTheEast() > 0 }
    assertEquals(SplitWorld.WEST_NODE_ID, world.east.bean<RemoteWatchers>().nodeOf(player.accountId))
  }

  @Test
  @Order(2)
  fun `a bestia on the other node's ground is shown to the player`() {
    await().atMost(WAIT).until { shownToPlayer.any { blob.toString() in it.toString() } }
  }

  @Test
  @Order(3)
  fun `the terrain of the chunk comes from its owner, with what was dug there`() {
    val dugTo = revisionInTheEast()
    assertEquals(0, world.onTick(world.west) { world.west.bean<ChunkService>().revisionOf(dugChunk) })

    await().atMost(WAIT).until { chunksShown().any { it.revision == dugTo } }
    assertTrue(dugTo > 0)
  }

  @Test
  @Order(4)
  fun `what is dug later reaches the player on top of the chunk it holds`() {
    val held = revisionInTheEast()
    await().atMost(WAIT).until { chunksShown().any { it.revision == held } }

    digInTheEast(BIG_HOLE)

    val dugTo = revisionInTheEast()
    assertTrue(dugTo > held)
    await().atMost(WAIT).until {
      val patched = shownToPlayer.any { it.hasChunkPatch() && it.chunkPatch.pos == dugPos() && it.chunkPatch.toRevision == dugTo }
      patched || chunksShown().any { it.revision == dugTo }
    }
  }

  /** @return a chunk the hole is in */
  private fun digInTheEast(radius: Double): ChunkPos {
    val terrain = world.east.bean<ChunkService>()
    val at = world.onTick(world.east) { get(blob, Position::class)!!.toVec3L() }
    val brush = CarveBrush.sphere(at.x + 0.5, at.y + 0.5, at.z - 1.0, radius)

    return world.onTick(world.east) { terrain.carve(brush).chunks.first { terrain.revisionOf(it) > 0 } }
  }

  private fun revisionInTheEast(): Int {
    return world.onTick(world.east) { world.east.bean<ChunkService>().revisionOf(dugChunk) }
  }

  private fun dugPos(): ChunkProto.ChunkPos {
    return ChunkCoords.toProto(dugChunk)
  }

  private fun chunksShown(): List<ChunkDataSMSGProto.ChunkDataSMSG> {
    return shownToPlayer.filter { it.hasChunkData() && it.chunkData.pos == dugPos() }.map { it.chunkData }
  }

  @Test
  @Order(5)
  fun `a bestia that dies there vanishes for the player`() {
    val shownBefore = shownToPlayer.size
    world.onTick(world.east) { destroy(blob) }

    await().atMost(WAIT).until { shownToPlayer.drop(shownBefore).any { blob.toString() in it.toString() } }
  }

  @Test
  @Order(6)
  fun `a player that walks away is no subscriber on the other node any more`() {
    player.goHome()

    await().atMost(WAIT).until { player.watchedInTheEast() == 0 }
  }

  private companion object {
    val WAIT: Duration = PlayerAtTheBorder.WAIT

    val SMALL_HOLE = CarveBrush.MIN_RADIUS + 0.5
    val BIG_HOLE = CarveBrush.MIN_RADIUS + 2.5
  }
}
