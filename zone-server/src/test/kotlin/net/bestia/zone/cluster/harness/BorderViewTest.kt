package net.bestia.zone.cluster.harness

import net.bestia.account.Authority
import net.bestia.bnet.proto.ChunkDataSMSGProto
import net.bestia.bnet.proto.ChunkProto
import net.bestia.bnet.proto.ChunkRequestCMSGProto.ChunkRequestCMSG
import net.bestia.bnet.proto.EnvelopeProto.Envelope
import net.bestia.bnet.proto.SelectMasterProto.SelectMasterCMSG
import net.bestia.worldgen.core.ChunkPos
import net.bestia.worldgen.voxel.CarveBrush
import net.bestia.zone.bestia.BestiaCatalogue
import net.bestia.zone.cluster.WorldCells
import net.bestia.zone.cluster.watch.RemoteWatchers
import net.bestia.zone.geometry.Vec3L
import net.bestia.zone.mocks.GameClientMockFactory.MockConnectionAdapter
import net.bestia.zone.movement.ecs.Grounded
import net.bestia.zone.movement.ecs.Position
import net.bestia.zone.scenarios.ScenarioDataSetup
import net.bestia.zone.session.ClientInbound
import net.bestia.zone.session.ConnectionInfoService
import net.bestia.zone.spawn.BestiaEntitySpawner
import net.bestia.zone.util.EntityId
import net.bestia.zone.world.WorldService
import net.bestia.zone.world.stream.ChunkCoords
import net.bestia.zone.world.stream.ChunkEntityVisibility
import net.bestia.zone.world.stream.ChunkService
import net.bestia.zone.world.stream.ChunkStreamInbox
import net.bestia.zone.world.stream.ChunkSubscriptionService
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
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
@TestMethodOrder(MethodOrderer.OrderAnnotation::class)
class BorderViewTest {

  private lateinit var world: SplitWorld
  private var accountId = 0L
  private lateinit var home: Vec3L
  private lateinit var westOfBorder: Vec3L
  private lateinit var eastOfBorder: Vec3L
  private var blob: EntityId = 0L
  private lateinit var dugChunk: ChunkPos

  private val shownToPlayer: List<Envelope>
    get() {
      return world.west.bean<MockConnectionAdapter>().relayed[accountId].orEmpty()
    }

  @BeforeAll
  fun start() {
    world = SplitWorld()
    val player = world.west.bean<ScenarioDataSetup.TestFixture>().account1
    accountId = player.account.id

    val socket = world.west.bean<ClientInbound>()
    socket.connected(accountId, Authority.entries.toSet())
    socket.received(accountId, Envelope.newBuilder().setSelectMaster(SelectMasterCMSG.newBuilder().setMasterId(player.masterIds.first())).build())
    val sessions = world.west.bean<ConnectionInfoService>()
    await().atMost(WAIT).until { sessions.hasActiveSession(accountId) }
    home = world.onTick(world.west) { get(sessions.getActiveEntityId(accountId), Position::class)!!.toVec3L() }

    val cells = world.west.bean<WorldCells>()
    val eastCell = cells.of(home) + 1
    val firstEastColumn = cells.columnsOf(eastCell).xs.first
    check(firstEastColumn > 0) { "The master stands in the last cell of its row; the test needs a cell east of it" }
    world.eastTakes(setOf(eastCell))

    val border = firstEastColumn.toLong() * world.west.bean<WorldService>().config.chunkSize
    westOfBorder = Vec3L(border - STEPS_FROM_BORDER, home.y, home.z)
    eastOfBorder = Vec3L(border + STEPS_FROM_BORDER, home.y, home.z)
  }

  @AfterAll
  fun stop() {
    world.close()
  }

  @Test
  @Order(1)
  fun `the owner of a chunk learns that a player of another node holds it`() {
    standAt(westOfBorder)
    val blobStandsIn = spawnBlobInTheEast()
    dugChunk = digInTheEast(SMALL_HOLE)

    // What a client does with a manifest: it asks for the chunks it does not hold.
    val offered = world.west.bean<ChunkSubscriptionService>()
    val asked = setOf(blobStandsIn, dugChunk)
    await().atMost(WAIT).until { world.onTick(world.west) { asked.all { offered.isAnnouncedTo(accountId, it) } } }
    val request = ChunkRequestCMSG.newBuilder()
      .addAllChunks(asked.map { ChunkCoords.toProto(it) })
    world.west.bean<ClientInbound>().received(accountId, Envelope.newBuilder().setChunkRequest(request).build())

    await().atMost(WAIT).until { watchedInTheEast() > 0 }
    assertEquals(SplitWorld.WEST_NODE_ID, world.east.bean<RemoteWatchers>().nodeOf(accountId))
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

  private fun spawnBlobInTheEast(): ChunkPos {
    world.east.bean<BestiaCatalogue>().learnset(BLOB)
    val spawner = world.east.bean<BestiaEntitySpawner>()
    blob = world.onTick(world.east) { spawner.spawnMob(this, BLOB, eastOfBorder, persistent = false) }

    val standing = world.east.bean<ChunkEntityVisibility>()
    await().atMost(WAIT).until { world.onTick(world.east) { has(blob, Grounded::class) && standing.chunkHolding(blob) != null } }

    return world.onTick(world.east) { standing.chunkHolding(blob)!! }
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
    standAt(home)

    await().atMost(WAIT).until { watchedInTheEast() == 0 }
  }

  private fun standAt(place: Vec3L) {
    world.west.bean<ChunkStreamInbox>().offerTeleport(ChunkStreamInbox.Teleport(accountId, place.x, place.y))
  }

  private fun watchedInTheEast(): Int {
    return world.onTick(world.east) { world.east.bean<ChunkSubscriptionService>().sentTo(accountId).size }
  }

  private companion object {
    val WAIT: Duration = Duration.ofSeconds(20)

    const val BLOB = 1L
    const val STEPS_FROM_BORDER = 8L
    val SMALL_HOLE = CarveBrush.MIN_RADIUS + 0.5
    val BIG_HOLE = CarveBrush.MIN_RADIUS + 2.5
  }
}
