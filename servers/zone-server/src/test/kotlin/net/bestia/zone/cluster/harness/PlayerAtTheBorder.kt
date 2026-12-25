package net.bestia.zone.cluster.harness

import net.bestia.zone.movement.ecs.GroundHeight
import net.bestia.zone.movement.ecs.Path
import net.bestia.zone.entity.VanishEntitySMSG
import java.util.concurrent.CopyOnWriteArrayList
import net.bestia.zone.ai.ecs.AiAgent
import net.bestia.protocol.StateBatchSmsgProto.EntityUpdate
import net.bestia.account.Authority
import net.bestia.protocol.ChunkRequestCMSGProto.ChunkRequestCMSG
import net.bestia.protocol.EnvelopeProto.Envelope
import net.bestia.protocol.SelectMasterProto.SelectMasterCMSG
import net.bestia.worldgen.core.ChunkPos
import net.bestia.zone.account.persistence.MasterRepository
import net.bestia.zone.account.persistence.findByIdOrThrow
import net.bestia.zone.bestia.BestiaCatalogue
import net.bestia.zone.cluster.WorldCells
import net.bestia.zone.geometry.Vec3L
import net.bestia.zone.mocks.GameClientMockFactory.MockConnectionAdapter
import net.bestia.zone.movement.ecs.Position
import net.bestia.zone.movement.ecs.Ungrounded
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
class PlayerAtTheBorder(
  private val world: SplitWorld,
  stepsFromBorder: Long = STEPS_FROM_BORDER,
) {

  val accountId: Long
  val masterName: String
  val home: Vec3L
  private val westOfBorder: Vec3L
  private val eastOfBorder: Vec3L

  /** A place on the east node's ground. */
  val acrossTheBorder: Vec3L
    get() {
      return eastOfBorder
    }

  val shown: List<Envelope>
    get() {
      return world.west.bean<MockConnectionAdapter>().relayed[accountId].orEmpty()
    }

  init {
    val player = world.newPlayer()
    accountId = player.account.id
    masterName = world.west.bean<MasterRepository>().findByIdOrThrow(player.masterIds.first()).name
    world.joined(this)

    // Without a buffer the mock socket keeps nothing of what its own node sends.
    world.west.bean<MockConnectionAdapter>().createdClientBuffer[accountId] = CopyOnWriteArrayList()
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
    if (!world.isSplit) world.eastTakes(setOf(eastCell))

    val border = firstEastColumn.toLong() * world.west.bean<WorldService>().config.chunkSize
    westOfBorder = Vec3L(border - stepsFromBorder, home.y, home.z)
    eastOfBorder = Vec3L(border + stepsFromBorder, home.y, home.z)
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
    world.raised(blob)

    val standing = world.east.bean<ChunkEntityVisibility>()
    await().atMost(WAIT).until { world.onTick(world.east) { !has(blob, Ungrounded::class) && standing.chunkHolding(blob) != null } }

    return blob to world.onTick(world.east) { standing.chunkHolding(blob)!! }
  }

  /** @return a bestia of the west node that stands far from the border */
  fun spawnBlobAtHome(): EntityId {
    world.west.bean<BestiaCatalogue>().learnset(BLOB)
    val spawner = world.west.bean<BestiaEntitySpawner>()

    return world.onTick(world.west) { spawner.spawnMob(this, BLOB, home, persistent = false) }.also { world.raised(it) }
  }

  /** @return a bestia of the west node next to the border, in the east node's ghost band. It does not walk. */
  fun spawnBlobWestOfTheBorder(): EntityId {
    world.west.bean<BestiaCatalogue>().learnset(BLOB)
    val spawner = world.west.bean<BestiaEntitySpawner>()
    val blob = world.onTick(world.west) {
      spawner.spawnMob(this, BLOB, westOfBorder, persistent = false).also { remove(it, AiAgent::class) }
    }
    world.raised(blob)
    val standing = world.west.bean<ChunkEntityVisibility>()
    await().atMost(WAIT).until { world.onTick(world.west) { !has(blob, Ungrounded::class) && standing.chunkHolding(blob) != null } }

    return blob
  }

  /** Before a bestia crosses and has to stay there: its own AI would walk it home over the border. */
  fun holdStill(bestia: EntityId) {
    world.onTick(world.west) {
      remove(bestia, AiAgent::class)
      remove(bestia, Path::class)
    }
  }

  /** Sets a bestia of the west node on the east node's ground. @return where it stands, the height aside */
  fun putAcrossTheBorder(entityId: EntityId): Vec3L {
    return put(entityId, eastOfBorder, on = world.west)
  }

  /** Step by step, as a bestia crosses in play: each step is one tick's news to whoever sees it. */
  fun walkAcrossTheBorder(entityId: EntityId) {
    world.onTick(world.west) {
      val from = get(entityId, Position::class)!!.toVec3L()
      add(entityId, Path((from.x + 1..eastOfBorder.x).mapTo(ArrayList()) { Vec3L(it, from.y, from.z) }))
    }
  }

  /** The way back, for an entity the east node simulates. */
  fun walkBackOverTheBorder(entityId: EntityId) {
    world.onTick(world.east) {
      val from = get(entityId, Position::class)!!.toVec3L()
      add(entityId, Path((from.x - 1 downTo westOfBorder.x).mapTo(ArrayList()) { Vec3L(it, from.y, from.z) }))
    }
  }

  /** The entity of the master, on whichever node plays it. */
  fun masterEntityId(): EntityId {
    val node = if (world.east.bean<ConnectionInfoService>().hasActiveSession(accountId)) world.east else world.west

    return node.bean<ConnectionInfoService>().getSelectedMasterEntityId(accountId)
  }

  fun isAtTheBorder(): Boolean {
    val master = masterEntityId()

    return world.onTick(world.west) { get(master, Position::class)?.x == westOfBorder.x }
  }

  /** As a client does, on the connection it has to the west node. Asks again for chunks it holds. */
  fun askAgainFor(chunk: ChunkPos) {
    val request = ChunkRequestCMSG.newBuilder().addChunks(ChunkCoords.toProto(chunk))
    world.west.bean<ClientInbound>().received(accountId, Envelope.newBuilder().setChunkRequest(request).build())
  }

  fun chunksSentByAnotherNode(): Int {
    return shown.count { it.hasChunkData() }
  }

  fun wasToldToHold(): Boolean {
    return shown.any { it.hasWorldHold() }
  }

  fun putWestOfTheBorder(entityId: EntityId, from: ZoneNode): Vec3L {
    return put(entityId, westOfBorder, on = from)
  }

  private fun put(entityId: EntityId, place: Vec3L, on: ZoneNode): Vec3L {
    world.onTick(on) {
      val position = get(entityId, Position::class)!!
      position.x = place.x
      position.y = place.y
    }

    return place
  }

  /** The chunk of the east node a bestia stands in after [putAcrossTheBorder]. */
  fun chunkAcrossTheBorder(): ChunkPos {
    // By the height of the ground there: it need not lie in the chunk layer the master's home is in.
    val ground = world.onTick(world.east) { world.east.bean<GroundHeight>().standingZAt(eastOfBorder) } ?: eastOfBorder.z

    return world.east.bean<ChunkEntityVisibility>().chunkAt(Vec3L(eastOfBorder.x, eastOfBorder.y, ground))
  }

  fun wasToldHealthOf(entityId: EntityId, current: Int): Boolean {
    return updatesOf(entityId).any { update -> update.componentsList.any { it.hasHealth() && it.health.current == current } }
  }

  /** The messages the west node made for the player itself, not those other nodes sent through it. */
  fun toldByTheWestNode(): List<Any> {
    return world.west.bean<MockConnectionAdapter>().createdClientBuffer[accountId].orEmpty().toList()
  }

  /** By either node. */
  fun wasToldItVanished(entityId: EntityId): Boolean {
    val byItsOwnNode = world.west.bean<MockConnectionAdapter>().createdClientBuffer[accountId].orEmpty()
      .any { it is VanishEntitySMSG && it.entityId == entityId }

    return byItsOwnNode || updatesOf(entityId).any { it.hasVanish() }
  }

  /** Whether the player holds [chunk] of its own node, so it sees what stands in it. */
  fun holds(chunk: ChunkPos): Boolean {
    return world.onTick(world.west) { chunk in world.west.bean<ChunkSubscriptionService>().sentTo(accountId) }
  }

  private fun updatesOf(entityId: EntityId): List<EntityUpdate> {
    return shown.flatMap { frame -> frame.stateBatch.updatesList.filter { it.entityId == entityId } }
  }

  companion object {
    val WAIT: Duration = Duration.ofSeconds(20)

    private const val BLOB = 1L
    private const val STEPS_FROM_BORDER = 8L
  }
}
