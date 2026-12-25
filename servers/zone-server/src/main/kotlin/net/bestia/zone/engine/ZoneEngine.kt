package net.bestia.zone.engine

import net.bestia.zone.persistence.WriteFence
import net.bestia.zone.ecs.core.Departure
import io.github.oshai.kotlinlogging.KotlinLogging
import jakarta.annotation.PreDestroy
import net.bestia.zone.movement.ecs.Position
import net.bestia.zone.identity.ecs.Account
import net.bestia.zone.identity.ecs.ActivePlayer
import net.bestia.zone.entity.ecs.Dead
import net.bestia.zone.sync.Dirtyable
import net.bestia.zone.ecs.core.RateLimitedLog
import net.bestia.zone.sync.Removable
import net.bestia.zone.util.AccountId
import net.bestia.zone.util.EntityId
import net.bestia.zone.ecs.core.EcsWorld
import net.bestia.zone.ecs.core.World
import net.bestia.zone.sync.dirtyableComponentTypes
import net.bestia.zone.ecs.core.isFatal
import net.bestia.zone.entity.ecs.StaticSync
import net.bestia.zone.entity.ecs.WorldObjectIdentity
import net.bestia.zone.aoi.EntityAudience
import net.bestia.zone.aoi.EntityVisibility
import net.bestia.zone.entity.VanishEntitySMSG
import net.bestia.zone.message.EntitySMSG
import net.bestia.zone.message.EntityUpdate
import net.bestia.zone.message.StateBatchSMSG
import net.bestia.zone.message.OutMessageProcessor
import net.bestia.zone.message.TickOutbox
import net.bestia.zone.metrics.TickMetrics
import net.bestia.zone.metrics.TickPulse
import org.springframework.stereotype.Service
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import net.bestia.zone.sync.SyncTargets
import net.bestia.zone.config.WorldRulesConfig
import net.bestia.zone.aoi.ActivePlayerAOIService
import net.bestia.zone.aoi.AoiLayer
import net.bestia.zone.aoi.EntityAOIService

/**
 * Owns the running ecs [World]: it drives the single-threaded tick loop and, after every tick, syncs
 * component changes to clients. For each dirty syncable component (see [Dirtyable]) it builds the matching
 * [net.bestia.zone.message.EntitySMSG] and routes it to whatever [SyncTargets] the component resolves, keeps
 * the area-of-interest services up to date from changed positions, and broadcasts a vanish for each
 * destroyed entity.
 *
 * Everything a tick sends is collected in the [TickOutbox] and leaves as one batch per account when the
 * tick ends; `channel.write` does not block, so the tick never waits on the network.
 */
@Service
class ZoneEngine(
  private val world: EcsWorld,
  private val config: WorldRulesConfig,
  private val entityAOIService: EntityAOIService,
  private val playerAOIService: ActivePlayerAOIService,
  private val outMessageProcessor: OutMessageProcessor,
  private val outbox: TickOutbox,
  private val entityVisibility: EntityVisibility,
  private val entityAudience: EntityAudience,
  private val snapshotBuilder: EntitySnapshotBuilder,
  private val tickMetrics: TickMetrics,
  private val fence: WriteFence = WriteFence.OPEN,
  private val pulse: TickPulse = TickPulse(),
) {

  private class Change(val msg: EntitySMSG, val targets: SyncTargets)

  private class RemovedComponentRecord(val entityId: EntityId, val change: Change)

  private val syncableComponentTypes = dirtyableComponentTypes

  private val tickExecutor = Executors.newSingleThreadExecutor { r -> Thread(r, TICK_THREAD_NAME) }
  private val removedComponentOutbox = ConcurrentLinkedQueue<RemovedComponentRecord>()

  /** A destroyed entity's vanish, with its audience taken while the entity could still be read. */
  private class VanishRecord(val update: EntityUpdate, val accountIds: List<AccountId>)

  /** Filled whenever an entity is destroyed, possibly off the tick; sent with the next sync's batches. */
  private val vanishOutbox = ConcurrentLinkedQueue<VanishRecord>()

  /** Each account's entity updates from one sync, sent as one [StateBatchSMSG] per account. */
  private class StateBatches {
    private val byAccount = LinkedHashMap<AccountId, MutableList<EntityUpdate>>()

    /** Encodes [update] now, so one that fails throws here and not later, when it would take the whole batch along. */
    fun add(accountId: AccountId, update: EntityUpdate) {
      update.encoded
      byAccount.getOrPut(accountId) { ArrayList() }.add(update)
    }

    fun forEach(action: (AccountId, List<EntityUpdate>) -> Unit) {
      byAccount.forEach(action)
    }

    val accounts: Int
      get() {
        return byAccount.size
      }

    val updates: Int
      get() {
        return byAccount.values.sumOf { it.size }
      }
  }

  @Volatile
  private var running = false

  private val stepNanos = TimeUnit.SECONDS.toNanos(1) / config.tickRate
  private val stepSeconds = 1f / config.tickRate
  private var clock = FixedStepClock(stepNanos, MAX_CATCH_UP_STEPS, System.nanoTime())

  /**
   * How far the world has been simulated, in Unix milliseconds. Not the time a batch leaves: a late tick would make
   * every walk in it look late to the clients that play it back.
   */
  private var simulatedMillis = System.currentTimeMillis().toDouble()

  init {
    tickMetrics.anomalySource("tick_sql") { TickSqlGuard.violations.get().toLong() }

    // Clean the area-of-interest services when an entity leaves the world, and broadcast a vanish
    // to whoever the entity was ever synced to (see notifyVanishOnDestroy).
    world.onDeparture { entityId, departure ->
      entityAOIService.removeEntityPosition(entityId)

      // Keyed by account rather than by entity - and EntityId is a typealias for Long, so nothing
      // catches the difference but the index. Only the anchor clears it: an account owns several entities,
      // and losing one it is not looking through must not blind it.
      if (world.has(entityId, ActivePlayer::class) && !world.isGhost(entityId)) {
        world.get(entityId, Account::class)?.accountId?.let { playerAOIService.removeEntityPosition(it) }
      }
      // Before forgetting it: notifyVanishOnDestroy asks who was watching, and that answer lives in the
      // index this drops.
      // An evicted entity lives on in another node's world, so its watchers are not told it is gone.
      if (departure == Departure.DESTROYED) notifyVanishOnDestroy(entityId)
      entityVisibility.forgot(entityId)
    }

    // Turn removals of opted-in components into client notifications. Fires only for explicit
    // single-component removals (not whole-entity destroy), resolving the message and the sync
    // targets right away, while the entity's other components are still readable and the owner is
    // still reachable. The removal is the component's own message type re-sent with
    // removed = true, not a separate generic notification - see Removable.
    world.onComponentRemoved { entityId, component ->
      if (component is Removable) {
        removedComponentOutbox.add(
          RemovedComponentRecord(
            entityId,
            Change(component.toRemovedMessage(world, entityId), component.syncTargets(world, entityId))
          )
        )
      }
    }
  }

  fun start() {
    if (running) return
    running = true
    restartClock()

    // execute, not submit: a Future nobody reads would swallow the error that ends the loop.
    tickExecutor.execute {
      try {
        runTickLoop()
      } catch (e: Throwable) {
        LOG.error(e) { "Zone tick loop died, the world no longer advances" }
        throw e
      }
    }
  }

  /**
   * Every step hands the systems the same delta; time lost to a long pause is dropped, see [FixedStepClock]. The
   * first step after a drop says how much went, see [World.skippedTime].
   */
  private fun runTickLoop() {
    LOG.info { "Zone ECS engine started @ ${config.tickRate}Hz" }
    world.bindTickThread()
    try {
      while (running) {
        pulse.beat()
        if (standsStill()) continue

        val droppedBefore = clock.droppedSteps
        val due = clock.dueSteps(System.nanoTime())
        val dropped = clock.droppedSteps - droppedBefore
        tickMetrics.stepsDropped(dropped)

        repeat(due) { step -> tickSafely(if (step == 0) dropped * stepSeconds else 0f) }
        awaitNextStep()
      }
    } finally {
      world.unbindTickThread()
    }
  }

  /** A node that cannot prove its id simulates nothing; the time it stood still is not caught up. */
  private fun standsStill(): Boolean {
    if (!fence.haltsWorld()) return false

    Thread.sleep(FENCED_POLL_MILLIS)
    restartClock()
    return true
  }

  private fun restartClock() {
    clock = FixedStepClock(stepNanos, MAX_CATCH_UP_STEPS, System.nanoTime())
    simulatedMillis = System.currentTimeMillis().toDouble()
  }

  private fun tickSafely(skippedTime: Float) {
    val started = System.nanoTime()

    try {
      tickOnce(stepSeconds, skippedTime)
    } catch (e: Throwable) {
      if (e.isFatal()) throw e
      tickMetrics.tickFailed()
      LOG.error(e) { "Error in zone tick: ${e.message}" }
    }

    val elapsed = System.nanoTime() - started
    tickMetrics.recordTotal(elapsed)
    if (elapsed > stepNanos) reportSlowTick(elapsed)
  }

  /** Between steps the tick thread runs posted work (tick-lane messages, leases), each burst one outbox batch. */
  private fun awaitNextStep() {
    while (running && clock.nextStepAt - System.nanoTime() > 0) {
      try {
        outbox.collect { world.runPostedUntil(clock.nextStepAt) }
      } catch (e: Throwable) {
        if (e.isFatal()) throw e
        tickMetrics.postedLoopFailed()
        LOG.error(e) { "Error while running posted work: ${e.message}" }
      }
    }
  }

  /**
   * Says out loud that a tick did not fit in its budget, and what it spent.
   *
   * **Every streaming budget in the zone is per tick**, so a tick that runs at two and a half times its
   * period quietly divides the whole streaming layer's throughput by two and a half. That is not visible from
   * anything else: `chunk-stream`'s numbers all read "per tick", the client sees terrain arriving slowly, and
   * the only symptom is a loading screen that hits its own failsafe with a half-built world behind it. There
   * was no line of log anywhere that said the tick was late.
   *
   * Rate limited to one line a second, with the suppressed count carried on it: a login into dense ground
   * overruns for tens of consecutive ticks, and one warning per tick would bury the breakdown it is for while
   * a single warning would understate a sustained problem as a blip.
   */
  private fun reportSlowTick(elapsedNanos: Long) {
    slowTicks++

    val now = System.nanoTime()
    val last = lastSlowTickReport
    if (last != null && now - last < SLOW_TICK_REPORT_INTERVAL_NANOS) return

    val suppressed = slowTicks - 1
    val dropped = clock.droppedSteps - droppedStepsReported
    lastSlowTickReport = now
    slowTicks = 0
    droppedStepsReported = clock.droppedSteps

    LOG.warn {
      "Zone tick took ${elapsedNanos / 1_000_000} ms against a ${stepNanos / 1_000_000} ms budget " +
          "(systems ${lastSystemsNanos / 1_000_000} ms, component sync ${lastSyncNanos / 1_000_000} ms): " +
          world.lastTickBreakdown() +
          (if (suppressed > 0) "; $suppressed more late ticks since the last of these" else "") +
          if (dropped > 0) "; $dropped steps dropped to catch up" else ""
    }
  }

  private var lastSlowTickReport: Long? = null
  private var slowTicks = 0
  private var droppedStepsReported = 0L

  /** The tick's two halves, split so the breakdown cannot be misread as the whole cost. */
  private var lastSystemsNanos = 0L
  private var lastSyncNanos = 0L

  @PreDestroy
  fun stop() {
    running = false
    pulse.rest()
    tickExecutor.shutdown()
    try {
      if (!tickExecutor.awaitTermination(5, TimeUnit.SECONDS)) tickExecutor.shutdownNow()
    } catch (_: InterruptedException) {
      tickExecutor.shutdownNow()
    }
  }

  /**
   * Ticks the world once and flushes; exposed for manual/in-process driving (e.g. tests) without
   * the background loop.
   */
  fun tickOnce(deltaTime: Float, skippedTime: Float = 0f) {
    outbox.collect {
      val started = System.nanoTime()
      world.tick(deltaTime, skippedTime)
      simulatedMillis += (deltaTime + skippedTime) * 1000.0

      val ticked = System.nanoTime()
      syncDirtyComponents()

      lastSystemsNanos = ticked - started
      lastSyncNanos = System.nanoTime() - ticked
      tickMetrics.recordParts(lastSystemsNanos, lastSyncNanos)
    }
  }

  private fun syncDirtyComponents() {
    val moved = reindexMoved()

    var drained = 0
    var stale = 0
    val perEntity = LinkedHashMap<EntityId, MutableList<Dirtyable>>()
    world.dirtyLog.drainDirtied { id, type ->
      drained++
      // A stale entry is normal: the component may since have been removed, replaced or already sent.
      val component = world.get(id, type) as? Dirtyable
      if (component == null || !component.isDirty()) {
        stale++
        return@drainDirtied
      }

      perEntity.getOrPut(id) { mutableListOf() }.add(component)
      component.clearDirty()
    }

    val removals = drainRemovedComponents()
    removals.keys.forEach { entityId -> perEntity.getOrPut(entityId) { mutableListOf() } }

    // Drained before the changes go out: a snapshot already carries every public component of an entity in the
    // order a client needs, so its receivers must not also get the changes, unordered and ahead of it.
    val deliveries = entityVisibility.drain()
    val snapshotReceivers = snapshotReceiversByEntity(deliveries)

    val batches = StateBatches()

    for ((entityId, comps) in perEntity) {
      syncSafely(entityId) {
        sendChanges(entityId, comps, removals[entityId].orEmpty(), snapshotReceivers[entityId].orEmpty(), batches)
      }
    }

    addVanishes(batches)
    addVisibilityChanges(deliveries, batches)
    send(batches)

    tickMetrics.recordSync(
      TickMetrics.SyncSample(
        drained = drained,
        stale = stale,
        entities = perEntity.size,
        components = perEntity.values.sumOf { it.size },
        moved = moved,
        batches = batches.accounts,
        updates = batches.updates,
        snapshots = deliveries.sumOf { it.appeared.size },
      )
    )
  }

  private fun send(batches: StateBatches) {
    val tick = world.tickCount

    batches.forEach { accountId, updates ->
      val batch = StateBatchSMSG(tick, updates, simulatedMillis.toLong())
      outMessageProcessor.sendToPlayer(accountId, batch)
    }
  }

  private fun snapshotReceiversByEntity(deliveries: List<EntityVisibility.Delivery>): Map<EntityId, Set<AccountId>> {
    val receivers = HashMap<EntityId, MutableSet<AccountId>>()

    for (delivery in deliveries) {
      delivery.appeared.forEach { entityId -> receivers.getOrPut(entityId) { HashSet() }.add(delivery.accountId) }
    }

    return receivers
  }

  /**
   * Keeps the area-of-interest services in step with every moved entity. Driven by [Position.moved] rather than
   * by the sync flag: a walking entity publishes one step in `MoveSystem.POSITION_RESYNC_STEPS` but has to be
   * indexed on every one of them.
   */
  private fun reindexMoved(): Int {
    var moved = 0
    world.dirtyLog.drainMoved { id ->
      val position = world.get(id, Position::class) ?: return@drainMoved
      if (!position.moved) return@drainMoved

      moved++
      position.clearMoved()
      val pos = position.toVec3L()

      // A promoted prop (world/prop/PropPromotionService) has just gained a real, dirty Position, and the
      // bare default below would silently re-home it from AoiLayer.STATIC to DYNAMIC - PerceptionSystem
      // queries DYNAMIC_ONLY, so a promoted prop must stay STATIC even while it can move through combat's
      // HP tracking.
      val layer = if (world.has(id, WorldObjectIdentity::class)) AoiLayer.STATIC else AoiLayer.DYNAMIC
      entityAOIService.setEntityPosition(id, pos, layer)

      // StaticSync rather than the layer above: the layer buckets the spatial index, this asks the one
      // question visibility cares about - whether the entity already reaches clients on the static batch.
      // A ghost is in the index above, so this node's entities find it. Its owner shows it to the clients and
      // counts its player; this node does neither.
      if (world.isGhost(id)) return@drainMoved

      if (!world.has(id, StaticSync::class)) entityVisibility.moved(id, pos)

      if (world.has(id, ActivePlayer::class)) {
        val accountId = world.get(id, Account::class)?.accountId
        if (accountId != null) playerAOIService.setEntityPosition(accountId, pos)
      }
    }

    return moved
  }

  private val syncFailureLog = RateLimitedLog()

  /** One entity that cannot be described or encoded must not cost every other entity its update. */
  private inline fun syncSafely(entityId: EntityId, sync: () -> Unit) {
    try {
      sync()
    } catch (e: Exception) {
      tickMetrics.syncFailed()
      syncFailureLog.emit { held -> LOG.error(e) { "Could not sync entity $entityId (+$held more)" } }
    }
  }

  private fun sendChanges(
    entityId: EntityId,
    comps: List<Dirtyable>,
    removals: List<Change>,
    gettingSnapshot: Set<AccountId>,
    batches: StateBatches,
  ) {
    val broadcastMsgs = mutableListOf<EntitySMSG>()
    val byAccountMsgs = LinkedHashMap<Long, MutableList<EntitySMSG>>()
    // Health and Mana usually change together; the party is resolved once for both.
    val audiences = HashMap<SyncTargets, Collection<AccountId>>()

    for (change in inSendOrder(entityId, comps, removals)) {
      if (change.targets is SyncTargets.PublicInRange) {
        broadcastMsgs.add(change.msg)
        continue
      }

      audiences.getOrPut(change.targets) { entityAudience.of(world, entityId, change.targets) }.forEach { accountId ->
        byAccountMsgs.getOrPut(accountId) { ArrayList() }.add(change.msg)
      }
    }

    if (broadcastMsgs.isNotEmpty()) {
      // One instance in every viewer's batch, so it is serialised once for all of them.
      val publicUpdate = EntityUpdate(entityId, broadcastMsgs)

      val audience = publicAudienceOf(entityId).filterNot { it in gettingSnapshot }
      broadcastMsgs.forEach { tickMetrics.entityMessage(it, audience.size) }
      audience.forEach { batches.add(it, publicUpdate) }
      tellRemovalsBeforeSnapshot(entityId, removals, gettingSnapshot, batches)
    }
    byAccountMsgs.forEach { (accountId, msgs) ->
      msgs.forEach { tickMetrics.entityMessage(it, 1) }
      batches.add(accountId, EntityUpdate(entityId, msgs))
    }
  }

  /**
   * Position leads deliberately: the client reconciles an arriving path against where it believes the entity is, so
   * it has to be told where the entity *is* before it is told where it is *going*. Removals come next: a component
   * put back in the same tick, or one that shares its message as casting and crafting do, must end as the new one.
   */
  private fun inSendOrder(entityId: EntityId, comps: List<Dirtyable>, removals: List<Change>): List<Change> {
    val (positions, others) = comps.partition { it is Position }

    return positions.map { changeOf(entityId, it) } + removals + others.map { changeOf(entityId, it) }
  }

  private fun changeOf(entityId: EntityId, component: Dirtyable): Change {
    return Change(component.toEntityMessage(entityId), component.syncTargets(world, entityId))
  }

  /** A snapshot says what an entity has, not what it lost, and its receiver may have known the entity before. */
  private fun tellRemovalsBeforeSnapshot(
    entityId: EntityId,
    removals: List<Change>,
    gettingSnapshot: Set<AccountId>,
    batches: StateBatches,
  ) {
    if (gettingSnapshot.isEmpty()) return
    val publicRemovals = removals.filter { it.targets is SyncTargets.PublicInRange }.map { it.msg }
    if (publicRemovals.isEmpty()) return

    val update = EntityUpdate(entityId, publicRemovals)
    publicAudienceOf(entityId).filter { it in gettingSnapshot }.forEach { batches.add(it, update) }
  }

  /** Who is told about a [SyncTargets.PublicInRange] change to [entityId]; see [EntityAudience]. */
  private fun publicAudienceOf(entityId: EntityId): Set<AccountId> {
    return entityAudience.of(world, entityId)
  }

  /**
   * Sends a full snapshot for every entity that has just come into an account's view.
   *
   * Built here rather than where the change was noticed because this is the one place that is on the tick
   * thread after every system - and a snapshot is a read of up to twenty-five components against sync
   * targets that may look at other entities.
   *
   * No budget of its own: arrivals are driven by chunks going out, which `ChunkStreamSystem` already meters
   * at `chunksPerTickPerPlayer`, so a login spreads over the same second or two the terrain does.
   */
  private fun addVisibilityChanges(deliveries: List<EntityVisibility.Delivery>, batches: StateBatches) {
    // One snapshot per entity per tick, however many accounts it appears to.
    val snapshots = HashMap<EntityId, EntitySnapshotBuilder.Snapshot>()

    for (delivery in deliveries) {
      for (entityId in delivery.appeared) {
        syncSafely(entityId) {
          val snapshot = snapshots.getOrPut(entityId) { snapshotBuilder.snapshotOf(world, entityId) }
            .updateFor(delivery.accountId)
          if (snapshot.messages.isNotEmpty()) batches.add(delivery.accountId, snapshot)
        }
      }

      for (entityId in delivery.vanished) {
        // The player keeps their own entities in sight, wherever these walk.
        if (entityAudience.ownerOf(world, entityId) == delivery.accountId) continue

        val vanish = VanishEntitySMSG(entityId, VanishEntitySMSG.VanishKind.OUT_OF_SIGHT)
        batches.add(delivery.accountId, EntityUpdate(entityId, listOf(vanish)))
      }
    }
  }

  /** The component removals since the last sync, per entity in the order they happened. */
  private fun drainRemovedComponents(): Map<EntityId, List<Change>> {
    val removals = LinkedHashMap<EntityId, MutableList<Change>>()
    while (true) {
      val record = removedComponentOutbox.poll() ?: break
      removals.getOrPut(record.entityId) { ArrayList() }.add(record.change)
    }

    return removals
  }

  private fun addVanishes(batches: StateBatches) {
    while (true) {
      val record = vanishOutbox.poll() ?: break
      record.accountIds.forEach { batches.add(it, record.update) }
    }
  }

  /**
   * An entity that was never synced to any client (no [Dirtyable] component) never told a client it
   * existed either, so it needs no vanish. One that was gets a [VanishEntitySMSG] in the next sync's batches,
   * addressed to the superset of every synced component's [SyncTargets] - resolved here, from
   * [EcsWorld.onDeparture], while the entity's components are still readable (see the ordering note on
   * [EcsWorld.departNow]).
   */
  private fun notifyVanishOnDestroy(entityId: EntityId) {
    val syncedComponents = syncableComponentTypes.mapNotNull { type -> world.get(entityId, type) as? Dirtyable }
    if (syncedComponents.isEmpty()) return

    val accountIds = vanishAudienceOf(entityId, syncedComponents.map { it.syncTargets(world, entityId) })
    if (accountIds.isEmpty()) return

    val dead = world.get(entityId, Dead::class)
    val kind = if (dead != null) VanishEntitySMSG.VanishKind.DEATH else VanishEntitySMSG.VanishKind.GONE
    val update = EntityUpdate(entityId, listOf(VanishEntitySMSG(entityId, kind, violent = dead?.violent == true)))

    vanishOutbox.add(VanishRecord(update, accountIds))
  }

  /**
   * Everyone who sees the entity when one of its components is public: that audience was told it exists, and
   * a party or guild member far away keeps its row. Otherwise everyone any of [targets] names.
   */
  private fun vanishAudienceOf(entityId: EntityId, targets: List<SyncTargets>): List<AccountId> {
    if (targets.any { it is SyncTargets.PublicInRange }) return publicAudienceOf(entityId).toList()

    return targets.flatMapTo(LinkedHashSet()) { entityAudience.of(world, entityId, it) }.toList()
  }

  companion object {
    private val LOG = KotlinLogging.logger { }
    private const val FENCED_POLL_MILLIS = 50L

    const val TICK_THREAD_NAME = "zone-tick"

    /** Shortest gap between two slow-tick warnings. See [reportSlowTick]. */
    private val SLOW_TICK_REPORT_INTERVAL_NANOS = TimeUnit.SECONDS.toNanos(1)

    /** Steps a late loop may run back to back before it gives up on the rest of the backlog. */
    private const val MAX_CATCH_UP_STEPS = 3
  }
}
