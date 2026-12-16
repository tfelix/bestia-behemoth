package net.bestia.zone.cluster.harness

import net.bestia.account.Authority
import net.bestia.bnet.proto.ChunkRequestCMSGProto.ChunkRequestCMSG
import net.bestia.bnet.proto.EnvelopeProto.Envelope
import net.bestia.bnet.proto.SelectMasterProto.SelectMasterCMSG
import net.bestia.worldgen.core.ChunkPos
import net.bestia.zone.bestia.BestiaCatalogue
import net.bestia.zone.cluster.WorldCells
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
import net.bestia.zone.world.stream.ChunkStreamInbox
import net.bestia.zone.world.stream.ChunkSubscriptionService
import org.awaitility.Awaitility.await
import java.time.Duration

/**
 * A player of the west node in a world whose next cell to the east belongs to the east node. It can stand at
 * the border and look across.
 */
class PlayerAtTheBorder(private val world: SplitWorld) {

  val accountId: Long
  val home: Vec3L
  private val westOfBorder: Vec3L
  private val eastOfBorder: Vec3L

  val shown: List<Envelope>
    get() {
      return world.west.bean<MockConnectionAdapter>().relayed[accountId].orEmpty()
    }

  init {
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

  fun standAtTheBorder() {
    standAt(westOfBorder)
  }

  fun goHome() {
    standAt(home)
  }

  private fun standAt(place: Vec3L) {
    world.west.bean<ChunkStreamInbox>().offerTeleport(ChunkStreamInbox.Teleport(accountId, place.x, place.y))
  }

  /** What a client does with a manifest: it asks for the chunks it does not hold. */
  fun askFor(chunks: Set<ChunkPos>) {
    val offered = world.west.bean<ChunkSubscriptionService>()
    await().atMost(WAIT).until { world.onTick(world.west) { chunks.all { offered.isAnnouncedTo(accountId, it) } } }

    val request = ChunkRequestCMSG.newBuilder().addAllChunks(chunks.map { ChunkCoords.toProto(it) })
    world.west.bean<ClientInbound>().received(accountId, Envelope.newBuilder().setChunkRequest(request).build())
  }

  fun isShown(entityId: EntityId): Boolean {
    return shown.any { frame -> frame.stateBatch.updatesList.any { it.entityId == entityId && !it.hasVanish() } }
  }

  /** How many chunks of the east node the player holds, as that node counts. */
  fun watchedInTheEast(): Int {
    return world.onTick(world.east) { world.east.bean<ChunkSubscriptionService>().sentTo(accountId).size }
  }

  /** @return the bestia and the chunk it stands in, on the east node's ground and in the player's sight */
  fun spawnBlobAcrossTheBorder(): Pair<EntityId, ChunkPos> {
    world.east.bean<BestiaCatalogue>().learnset(BLOB)
    val spawner = world.east.bean<BestiaEntitySpawner>()
    val blob = world.onTick(world.east) { spawner.spawnMob(this, BLOB, eastOfBorder, persistent = false) }

    val standing = world.east.bean<ChunkEntityVisibility>()
    await().atMost(WAIT).until { world.onTick(world.east) { has(blob, Grounded::class) && standing.chunkHolding(blob) != null } }

    return blob to world.onTick(world.east) { standing.chunkHolding(blob)!! }
  }

  /** @return a bestia of the west node that stands far from the border */
  fun spawnBlobAtHome(): EntityId {
    world.west.bean<BestiaCatalogue>().learnset(BLOB)
    val spawner = world.west.bean<BestiaEntitySpawner>()

    return world.onTick(world.west) { spawner.spawnMob(this, BLOB, home, persistent = false) }
  }

  companion object {
    val WAIT: Duration = Duration.ofSeconds(20)

    private const val BLOB = 1L
    private const val STEPS_FROM_BORDER = 8L
  }
}
