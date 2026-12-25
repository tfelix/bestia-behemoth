package net.bestia.zone.engine

import io.micrometer.core.instrument.simple.SimpleMeterRegistry
import io.mockk.clearMocks
import io.mockk.MockKMatcherScope
import io.mockk.mockk
import io.mockk.slot
import io.mockk.verify
import net.bestia.zone.battle.ecs.skill.CastingComponentSMSG
import net.bestia.zone.battle.ecs.skill.Crafting
import net.bestia.zone.identity.ecs.Account
import net.bestia.zone.identity.ecs.OwnedBestia
import net.bestia.zone.session.ConnectionInfoService
import net.bestia.zone.entity.ecs.Dead
import net.bestia.zone.ecs.core.Phase
import net.bestia.zone.ecs.core.System
import net.bestia.zone.ecs.core.World
import net.bestia.zone.ecs.core.testWorld
import net.bestia.zone.item.ecs.CarryCapacity
import net.bestia.zone.item.ecs.CarryCapacityComponentSMSG
import net.bestia.zone.entity.ecs.EntityVisual
import net.bestia.zone.entity.ecs.VisualComponentSMSG
import net.bestia.zone.entity.ecs.VisualKind
import net.bestia.zone.movement.ecs.Path
import net.bestia.zone.movement.ecs.PathSMSG
import net.bestia.zone.movement.ecs.Position
import net.bestia.zone.aoi.EntityAudience
import net.bestia.zone.movement.ecs.PositionSMSG
import net.bestia.zone.aoi.EntityVisibility
import net.bestia.zone.entity.ecs.StaticSync
import net.bestia.zone.entity.VanishEntitySMSG
import net.bestia.zone.geometry.Vec3L
import net.bestia.zone.util.EntityId
import net.bestia.zone.message.OutMessageProcessor
import net.bestia.zone.message.TickOutbox
import net.bestia.zone.message.SMSG
import net.bestia.zone.metrics.TickMetrics
import org.awaitility.Awaitility.await
import net.bestia.protocol.StateBatchSmsgProto
import net.bestia.zone.message.EntitySMSG
import net.bestia.zone.message.StateBatchSMSG
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.time.Duration
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.atomic.AtomicInteger
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import net.bestia.zone.ecs.core.EcsWorld
import net.bestia.zone.sync.SyncTargets
import net.bestia.zone.config.WorldRulesConfig
import net.bestia.zone.aoi.ActivePlayerAOIService
import net.bestia.zone.aoi.EntityAOIService
import net.bestia.zone.aoi.RecordingEntityVisibility

/**
 * Covers what [ZoneEngine] does between ticks, rather than what any one system does:
 *
 *  - the dirty-component flush, which decides who each change is addressed to;
 *  - vanish-on-destroy ([ZoneEngine.notifyVanishOnDestroy]) - an entity that was never synced to a
 *    client needs no vanish, one that was gets broadcast to the superset of its synced components'
 *    [SyncTargets];
 *  - component removals that mean something to the client, via
 *    [net.bestia.zone.sync.Removable.toRemovedMessage].
 */
class ZoneEngineTest {

  private val entityAOIService = EntityAOIService()
  private val outMessageProcessor = mockk<OutMessageProcessor>(relaxed = true)
  private val outbox = TickOutbox(mockk(relaxed = true))

  /** Records what it is told, so the position sweep's static/dynamic split can be asserted. */
  private val entityVisibility = RecordingEntityVisibility()
  private val sessions = ConnectionInfoService()

  /** An account that holds the chunk an entity stands in, and is therefore its audience. */
  private val watcher = 90_002L

  /** Makes [watcher] an observer of [entityId], the way holding its chunk would. */
  private fun watched(entityId: EntityId): EntityId {
    entityVisibility.observers[entityId] = setOf(watcher)

    return entityId
  }

  private val meters = SimpleMeterRegistry()

  private object ProbeSMSG : EntitySMSG {
    override val entityId = 1L

    override fun writeTo(update: StateBatchSmsgProto.EntityUpdate.Builder) {}
  }

  private lateinit var world: EcsWorld
  private lateinit var zoneEngine: ZoneEngine

  @BeforeEach
  fun setUp() {
    world = testWorld()
    zoneEngine = engineFor(world)
  }

  private fun engineFor(world: EcsWorld): ZoneEngine {
    return ZoneEngine(
      world = world,
      config = WorldRulesConfig(tickRate = 20),
      entityAOIService = entityAOIService,
      playerAOIService = ActivePlayerAOIService(),
      outMessageProcessor = outMessageProcessor,
      outbox = outbox,
      entityVisibility = entityVisibility,
      entityAudience = EntityAudience(entityVisibility, sessions),
      snapshotBuilder = EntitySnapshotBuilder(EntityAudience(entityVisibility, sessions)),
      tickMetrics = TickMetrics(meters, WorldRulesConfig(tickRate = 20)),
    )
  }

  @Test
  fun `a tick is recorded as its systems and its sync`() {
    zoneEngine.tickOnce(0.05f)

    assertEquals(1L, meters.get("zone.tick.duration").tag("part", "systems").timer().count())
    assertEquals(1L, meters.get("zone.tick.duration").tag("part", "sync").timer().count())
  }

  @Test
  fun `an entity message is counted by its type for each receiver`() {
    val metrics = TickMetrics(meters, WorldRulesConfig(tickRate = 20))
    val message = ProbeSMSG

    metrics.entityMessage(message, 3)
    metrics.entityMessage(message, 2)

    assertEquals(5.0, meters.get("zone.sync.messages").tag("type", "ProbeSMSG").counter().count())
  }

  @Test
  fun `SQL on the tick thread is exported as an anomaly`() {
    val before = meters.get("zone.anomalies").tag("kind", "tick_sql").functionCounter().count()

    TickSqlGuard.violations.incrementAndGet()

    assertEquals(before + 1, meters.get("zone.anomalies").tag("kind", "tick_sql").functionCounter().count())
  }

  @Test
  fun `what the sync half drained is counted`() {
    world.createEntity { id ->
      add(id, Position.fromVec3(Vec3L(1, 2, 0)))
      add(id, EntityVisual(VisualKind.ITEM, 1L))
    }

    zoneEngine.tickOnce(0.05f)

    val live = meters.get("zone.sync.dirty").tag("outcome", "live").counter().count()
    val stale = meters.get("zone.sync.dirty").tag("outcome", "stale").counter().count()
    assertTrue(live + stale > 0, "a new entity has components to send")
    assertEquals(1.0, meters.get("zone.sync.entities").counter().count())
  }

  @Test
  fun `destroying an entity with a publicly synced component broadcasts a vanish`() {
    val pos = Vec3L(1, 2, 0)
    val entity = world.createEntity { id ->
      add(id, Position.fromVec3(pos))
      add(id, EntityVisual(VisualKind.ITEM, 1L))
    }

    watched(entity)

    world.destroy(entity)
    zoneEngine.tickOnce(0.05f)

    verify(timeout = 1000) {
      outMessageProcessor.sendToPlayer(watcher, batchWith(VanishEntitySMSG(entity, VanishEntitySMSG.VanishKind.GONE)))
    }
  }

  @Test
  fun `destroying an entity tagged Dead broadcasts a death vanish`() {
    val pos = Vec3L(1, 2, 0)
    val entity = world.createEntity { id ->
      add(id, Position.fromVec3(pos))
      add(id, EntityVisual(VisualKind.ITEM, 1L))
      add(id, Dead())
    }

    watched(entity)

    world.destroy(entity)
    zoneEngine.tickOnce(0.05f)

    verify(timeout = 1000) {
      outMessageProcessor.sendToPlayer(watcher, batchWith(VanishEntitySMSG(entity, VanishEntitySMSG.VanishKind.DEATH)))
    }
  }

  @Test
  fun `a violent death says so in its vanish`() {
    val entity = world.createEntity { id ->
      add(id, Position.fromVec3(Vec3L(1, 2, 0)))
      add(id, EntityVisual(VisualKind.ITEM, 1L))
      add(id, Dead().also { it.violent = true })
    }

    watched(entity)

    world.destroy(entity)
    zoneEngine.tickOnce(0.05f)

    val vanish = VanishEntitySMSG(entity, VanishEntitySMSG.VanishKind.DEATH, violent = true)
    verify(timeout = 1000) { outMessageProcessor.sendToPlayer(watcher, batchWith(vanish)) }
  }

  @Test
  fun `evicting a watched entity sends no vanish, it lives on in another node's world`() {
    val entity = world.createEntity { id ->
      add(id, Position.fromVec3(Vec3L(1, 2, 0)))
      add(id, EntityVisual(VisualKind.ITEM, 1L))
    }
    watched(entity)
    zoneEngine.tickOnce(0.05f)
    clearMocks(outMessageProcessor, answers = false)

    world.evict(entity)
    zoneEngine.tickOnce(0.05f)

    verify(exactly = 0) { outMessageProcessor.sendToPlayer(any<Long>(), any<SMSG>()) }
  }

  @Test
  fun `destroying an entity with no synced component sends no vanish`() {
    // Position is itself Dirtyable (always PublicInRange), so giving the entity one would defeat the
    // point of this test - it must have no Dirtyable component at all.
    val entity = world.createEntity { }

    world.destroy(entity)
    zoneEngine.tickOnce(0.05f)

    verify(exactly = 0) { outMessageProcessor.sendToPlayer(any<Long>(), any<SMSG>()) }
  }

  @Test
  fun `a moving dynamic entity is announced to the visibility index`() {
    val entity = world.createEntity { id ->
      add(id, Position(1, 2, 0))
      add(id, EntityVisual(VisualKind.BESTIA, 1L))
    }

    zoneEngine.tickOnce(0.05f)

    assertEquals(listOf(entity to Vec3L(1, 2, 0)), entityVisibility.moves)
  }

  @Test
  fun `a static entity is kept out of the visibility index`() {
    // A promoted prop - a tree or a player-built wall that got attacked - gains a real, dirty Position while
    // still reaching clients on its chunk's static batch, so announcing it here would deliver it twice.
    world.createEntity { id ->
      add(id, Position(1, 2, 0))
      add(id, StaticSync)
    }

    zoneEngine.tickOnce(0.05f)

    assertEquals(emptyList(), entityVisibility.moves)
  }

  @Test
  fun `destroying an entity retracts it from the visibility index`() {
    val entity = world.createEntity { id -> add(id, Position(1, 2, 0)) }
    zoneEngine.tickOnce(0.05f)

    world.destroy(entity)

    assertEquals(listOf(entity), entityVisibility.forgotten)
  }

  @Test
  fun `an entity that cannot be encoded does not cost the others their update`() {
    val broken = watched(world.createEntity { id ->
      add(id, Position(0, 0, 0))
      add(id, Path(mutableListOf(Vec3L(1, 0, 0), Vec3L(Long.MIN_VALUE + 1, 0, 0))))
    })
    val healthy = watched(world.createEntity { id -> add(id, Position(1, 2, 0)) })

    zoneEngine.tickOnce(0.05f)

    verify { outMessageProcessor.sendToPlayer(watcher, match<SMSG> { it.isAbout(healthy) && !it.isAbout(broken) }) }
    assertEquals(1.0, meters.get("zone.anomalies").tag("kind", "sync_failure").counter().count())
  }

  private fun SMSG.isAbout(entityId: EntityId): Boolean {
    return this is StateBatchSMSG && updates.any { it.entityId == entityId }
  }

  @Test
  fun `an entity leaving a client's view is vanished as out of sight`() {
    val entity = world.createEntity { id -> add(id, Position(1, 2, 0)) }
    entityVisibility.queued = listOf(
      EntityVisibility.Delivery(accountId = watcher, appeared = emptyList(), vanished = listOf(entity))
    )

    zoneEngine.tickOnce(0.05f)

    verify(timeout = 1000) {
      outMessageProcessor.sendToPlayer(watcher, batchWith(VanishEntitySMSG(entity, VanishEntitySMSG.VanishKind.OUT_OF_SIGHT)))
    }
  }

  @Test
  fun `a player's own bestia leaving their view is not vanished for them`() {
    val masterId = 7L
    val owner = 90_003L
    val master = world.createEntity { id -> add(id, Position(0, 0, 0)) }
    sessions.activateSession(owner, masterId, master)
    val bestia = world.createEntity { id ->
      add(id, Position(1, 2, 0))
      add(id, Account(owner))
      add(id, OwnedBestia(masterId, playerBestiaId = 21L))
    }
    entityVisibility.queued = listOf(
      EntityVisibility.Delivery(accountId = owner, appeared = emptyList(), vanished = listOf(bestia)),
      EntityVisibility.Delivery(accountId = watcher, appeared = emptyList(), vanished = listOf(bestia)),
    )

    zoneEngine.tickOnce(0.05f)

    verify(timeout = 1000) {
      outMessageProcessor.sendToPlayer(watcher, batchWith(VanishEntitySMSG(bestia, VanishEntitySMSG.VanishKind.OUT_OF_SIGHT)))
    }
    verify(exactly = 0) {
      outMessageProcessor.sendToPlayer(owner, batchWith(VanishEntitySMSG(bestia, VanishEntitySMSG.VanishKind.OUT_OF_SIGHT)))
    }
  }

  @Test
  fun `an entity coming into view is sent once, as its snapshot`() {
    val entity = watched(world.createEntity { id ->
      add(id, Position(1, 2, 0))
      add(id, EntityVisual(VisualKind.ITEM, 1L))
    })
    entityVisibility.queued = listOf(
      EntityVisibility.Delivery(accountId = watcher, appeared = listOf(entity), vanished = emptyList())
    )

    zoneEngine.tickOnce(0.05f)

    // The snapshot goes out ordered visual first; the same components dirty from the spawn must not go too.
    verify(timeout = 1000) {
      outMessageProcessor.sendToPlayer(watcher, match<SMSG> { sent ->
        val messages = (sent as StateBatchSMSG).messages
        messages.first() is VisualComponentSMSG && messages.count { it is VisualComponentSMSG } == 1
      })
    }
  }

  @Test
  fun `removing a path tells observers the entity stopped, and where`() {
    // Seven places take a Path off an entity and only one of them is a walk finishing; combat, sleep,
    // death, a stop command and a teleport all cut one short. None dirties Position, so before the
    // removal was announced every observer walked the entity on to the end of a path it was no longer
    // following and left it there - permanently, since a stationary entity never goes dirty again.
    val pos = Vec3L(4, 5, 6)
    val entity = world.createEntity { id ->
      add(id, Position.fromVec3(pos))
      add(id, Path(mutableListOf(Vec3L(9, 9, 6))))
    }
    zoneEngine.tickOnce(0.05f)
    watched(entity)

    world.remove(entity, Path::class)
    zoneEngine.tickOnce(0.05f)

    verify(timeout = 1000) {
      outMessageProcessor.sendToPlayer(watcher, batchWith(PathSMSG(entity, emptyList(), pos)))
    }
  }

  @Test
  fun `a stop reports where the entity is now, not where it was walking to`() {
    // What RespawnSystem and the GM teleport in ChunkStreamSystem both do: move the entity and drop
    // its path in the same breath. A stop position remembered from the last step walked would have
    // snapped every observer back to where the entity died.
    val entity = world.createEntity { id ->
      add(id, Position(4, 5, 6))
      add(id, Path(mutableListOf(Vec3L(9, 9, 6))))
    }
    zoneEngine.tickOnce(0.05f)
    watched(entity)

    world.get(entity, Position::class)!!.apply {
      x = 100
      y = 200
    }
    world.remove(entity, Path::class)
    zoneEngine.tickOnce(0.05f)

    val respawn = Vec3L(100, 200, 6)
    verify(timeout = 1000) {
      outMessageProcessor.sendToPlayer(watcher, batchWith(PathSMSG(entity, emptyList(), respawn)))
    }
  }

  @Test
  fun `an unpublished step still moves the entity in the area-of-interest index`() {
    // MoveSystem steps through Position.stepTo, which does not mark the position for sync. The index
    // has to follow it anyway - it is what decides who receives a broadcast and what a skill can hit.
    val entity = world.createEntity { id -> add(id, Position(0, 0, 0)) }
    zoneEngine.tickOnce(0.05f)

    world.get(entity, Position::class)!!.stepTo(50, 50, 0)
    zoneEngine.tickOnce(0.05f)

    assertEquals(
      setOf(entity),
      entityAOIService.queryEntitiesInCube(Vec3L(50, 50, 0), 4),
      "the index must know about a step the client was not told about"
    )
  }

  @Test
  fun `destroying an entity with only an owner-only synced component notifies just the owner`() {
    val accountId = 42L
    val entity = world.createEntity { id ->
      add(id, Account(accountId))
      add(id, CarryCapacity(current = 0, max = 100))
    }

    world.destroy(entity)
    zoneEngine.tickOnce(0.05f)

    verify(timeout = 1000) {
      outMessageProcessor.sendToPlayer(accountId, batchWith(VanishEntitySMSG(entity, VanishEntitySMSG.VanishKind.GONE)))
    }
  }

  /**
   * A position is not what makes a component deliverable. An `OwnerOnly` component is addressed to an
   * account, and an entity may legitimately have no place in the world at all - so the flush must not
   * quietly require one.
   */
  @Test
  fun `an entity with no position still syncs its owner-only components`() {
    val accountId = 43L
    val entity = world.createEntity { id ->
      add(id, Account(accountId))
      add(id, CarryCapacity(current = 0, max = 100))
    }

    zoneEngine.tickOnce(0.05f)

    verify(timeout = 1000) {
      outMessageProcessor.sendToPlayer(accountId, batchWith(CarryCapacityComponentSMSG(entity, current = 0, max = 100)))
    }
  }

  /** A state batch that carries [expected]; entity state only ever leaves in one. */
  private fun MockKMatcherScope.batchWith(expected: EntitySMSG): SMSG {
    return match { it is StateBatchSMSG && expected in it.messages }
  }

  @Test
  fun `a throwing system does not keep dirty components from syncing`() {
    val failing = object : System {
      override val phase = Phase.UPKEEP
      override fun update(world: World, deltaTime: Float) {
        error("boom")
      }
    }
    val world = testWorld(systems = listOf(failing))
    val engine = engineFor(world)
    val accountId = 44L
    val entity = world.createEntity { id ->
      add(id, Account(accountId))
      add(id, CarryCapacity(current = 0, max = 100))
    }

    engine.tickOnce(0.05f)

    verify(timeout = 1000) {
      outMessageProcessor.sendToPlayer(accountId, batchWith(CarryCapacityComponentSMSG(entity, current = 0, max = 100)))
    }
  }

  @Test
  fun `the tick loop survives an Error thrown by a system`() {
    val runs = AtomicInteger()
    val failsOnce = object : System {
      override val phase = Phase.UPKEEP
      override fun update(world: World, deltaTime: Float) {
        if (runs.incrementAndGet() == 1) TODO("not built yet")
      }
    }
    val engine = engineFor(testWorld(systems = listOf(failsOnce)))

    engine.start()
    try {
      await().atMost(Duration.ofSeconds(5)).until { runs.get() >= 3 }
    } finally {
      engine.stop()
    }
  }

  @Test
  fun `a running engine hands every system the same fixed step`() {
    val deltas = ConcurrentLinkedQueue<Float>()
    val recorder = object : System {
      override val phase = Phase.UPKEEP
      override fun update(world: World, deltaTime: Float) {
        deltas.add(deltaTime)
      }
    }
    val engine = engineFor(testWorld(systems = listOf(recorder)))

    engine.start()
    try {
      await().atMost(Duration.ofSeconds(5)).until { deltas.size >= 5 }
    } finally {
      engine.stop()
    }

    assertEquals(setOf(0.05f), deltas.toSet())
  }

  @Test
  fun `the steps a slow tick costs reach the next tick as skipped time`() {
    // Clients walk every entity on their own clocks, so time the world drops is ground the server's walks fall
    // behind them by. MoveSystem makes it up from World.skippedTime, which therefore has to account for every
    // dropped step exactly once.
    val skipped = ConcurrentLinkedQueue<Float>()
    val ticks = AtomicInteger()
    val hitch = object : System {
      override val phase = Phase.UPKEEP
      override fun update(world: World, deltaTime: Float) {
        skipped.add(world.skippedTime)
        // One tick far over its budget, the way a tick that streams fresh terrain runs: 400 ms against 50.
        if (ticks.getAndIncrement() == 0) Thread.sleep(400)
      }
    }
    val engine = engineFor(testWorld(systems = listOf(hitch)))

    engine.start()
    try {
      await().atMost(Duration.ofSeconds(5)).until { skipped.size >= 10 }
    } finally {
      engine.stop()
    }

    val dropped = meters.get("zone.tick.dropped.steps").counter().count()
    assertTrue(dropped >= 5, "400 ms is 8 steps and the loop catches up 3, yet only $dropped were dropped")
    assertEquals(dropped * 0.05, skipped.sumOf { it.toDouble() }, 0.001, "every dropped step, handed on once")
  }

  @Test
  fun `an entity nothing changed on sends nothing on the next tick`() {
    val accountId = 45L
    world.createEntity { id ->
      add(id, Account(accountId))
      add(id, CarryCapacity(current = 0, max = 100))
    }
    zoneEngine.tickOnce(0.05f)
    clearMocks(outMessageProcessor, answers = false)

    zoneEngine.tickOnce(0.05f)

    verify(exactly = 0) { outMessageProcessor.sendToPlayer(any<Long>(), any<SMSG>()) }
  }

  @Test
  fun `a component added back after a removal is sent again`() {
    val accountId = 46L
    val entity = world.createEntity { id ->
      add(id, Account(accountId))
      add(id, CarryCapacity(current = 0, max = 100))
    }
    zoneEngine.tickOnce(0.05f)

    world.remove(entity, CarryCapacity::class)
    world.add(entity, CarryCapacity(current = 7, max = 100))
    zoneEngine.tickOnce(0.05f)

    verify {
      outMessageProcessor.sendToPlayer(accountId, batchWith(CarryCapacityComponentSMSG(entity, current = 7, max = 100)))
    }
  }

  /** Crafting and casting are one bar to the client, so the end of the old one must not close the new one. */
  @Test
  fun `a craft that follows the last one in the same tick keeps its bar`() {
    val entity = world.createEntity { id ->
      add(id, Position(1, 2, 0))
      add(id, Crafting(recipeId = 1, targetUniqueId = 0, totalSeconds = 2f))
    }
    zoneEngine.tickOnce(0.05f)
    watched(entity)

    world.remove(entity, Crafting::class)
    world.add(entity, Crafting(recipeId = 1, targetUniqueId = 0, totalSeconds = 5f))
    zoneEngine.tickOnce(0.05f)

    val sent = slot<SMSG>()
    verify { outMessageProcessor.sendToPlayer(watcher, capture(sent)) }
    val bars = (sent.captured as StateBatchSMSG).messages.filterIsInstance<CastingComponentSMSG>()
    assertEquals(listOf(true, false), bars.map { it.removed })
    assertEquals(5f, bars.last().totalSeconds)
  }

  @Test
  fun `an entity's position goes out ahead of its path`() {
    val pos = Vec3L(1, 2, 0)
    // Path first: the dirty log is in marking order, so this is the order a flush would otherwise send in.
    val entity = world.createEntity { id ->
      add(id, Path(mutableListOf(Vec3L(2, 2, 0))))
      add(id, Position.fromVec3(pos))
    }
    watched(entity)

    zoneEngine.tickOnce(0.05f)

    val sent = slot<SMSG>()
    verify(timeout = 1000) { outMessageProcessor.sendToPlayer(watcher, capture(sent)) }

    assertEquals(
      listOf(PositionSMSG::class, PathSMSG::class),
      (sent.captured as StateBatchSMSG).messages.map { it::class },
      "entity.gd reconciles an arriving path against where it thinks the entity is"
    )
  }
}
