package net.bestia.zone.ecs.core

import io.github.oshai.kotlinlogging.KotlinLogging
import net.bestia.zone.util.EntityId

import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicLongArray
import kotlin.reflect.KClass

/**
 * The engine behind [World] and [WorldView]: entities, component stores, the system scheduler, and the
 * tick itself. Only the engine (`ZoneEngine`, boot runners, tests) holds this type; gameplay code sees
 * [World].
 *
 * ### Tick pipeline (deterministic, single tick thread)
 * ```
 * tick(dt):
 *   1. run posted work          -> tick-lane messages, leases, skill resolutions
 *   2. run due systems          -> scheduler (parallel waves)
 *   3. apply deferred structural changes emitted by systems
 * ```
 *
 * ### Threading
 * The tick thread owns the world and uses its accessors directly. Every other thread goes through a
 * [WorldView] scope, which borrows the world between two ticks, or [post]s work; see [WorldOwnership].
 * Structural changes requested while systems are iterating are deferred to a safe sync point.
 *
 * ### Outbound sync
 * A component knows whether it needs re-sending (see [DirtyTracked]). Mutating it through its own setters
 * marks it dirty, which also enters it into [dirtyLog]; the flush visits only those entries.
 */
class EcsWorld(
  parallelSystems: Boolean = false,
  idGenerator: EntityIdGenerator,
  systems: Iterable<System> = emptyList(),
  private val undeclaredAccess: UndeclaredAccess = UndeclaredAccess.OFF,
  spreadsUpkeep: Boolean = false,
) : World, WorldView {
  /** What changed since the last sync; see [DirtyTracked] and [SpatiallyIndexed]. */
  val dirtyLog = DirtyLog()

  private val entities = EntityRegistry(idGenerator)
  private val stores = ConcurrentHashMap<KClass<out Component>, ComponentStore<out Component>>()
  private val scheduler = SystemScheduler(parallelSystems, spreadsUpkeep = spreadsUpkeep)
  private val deferred = ConcurrentLinkedQueue<() -> Unit>()

  /** What [getOrAdd] made this tick and [deferred] has not stored yet. */
  private val awaitingAdd = ConcurrentHashMap<Pair<EntityId, KClass<out Component>>, Component>()

  init {
    scheduler.registerAll(systems)
  }

  private val owner = WorldOwnership()
  private val departureListeners = CopyOnWriteArrayList<(EntityId, Departure) -> Unit>()
  private val componentRemovedListeners = CopyOnWriteArrayList<(EntityId, Component) -> Unit>()

  @Volatile
  private var iterating = false

  override fun <T> read(block: World.() -> T): T = owner.withWorld { this.block() }

  override fun <T> modify(id: EntityId, block: World.(EntityId) -> T): T? = owner.withWorld {
    if (!entities.isAlive(id)) return@withWorld null

    WorldChanges.record()
    this.block(id)
  }

  /** Makes the calling thread the tick thread, which from now on owns the world. */
  fun bindTickThread() {
    owner.bindTickThread()
  }

  fun unbindTickThread() {
    owner.unbindTickThread()
  }

  override fun post(task: World.() -> Unit) {
    WorldChanges.record()
    owner.post { this.task() }
  }

  /** Runs posted work until [deadlineNanos] ([java.lang.System.nanoTime] scale). Tick thread only. */
  fun runPostedUntil(deadlineNanos: Long) {
    owner.runQueuedUntil(deadlineNanos)
  }

  /**
   * Registers a hook fired (on the tick thread) whenever an entity leaves this world, destroyed or evicted. For
   * whatever indexes entities of this world: both ways the entry must go.
   */
  fun onDeparture(handler: (EntityId, Departure) -> Unit) {
    departureListeners.add(handler)
  }

  /**
   * Registers a hook fired whenever a single component is *explicitly* removed from a still-alive
   * entity (via [remove]), receiving the removed instance. It deliberately does NOT fire when a
   * whole entity is destroyed ([destroy] wipes stores directly) — that case is a vanish, not a
   * per-component removal. Used by the sync layer to notify clients of component removals without
   * the ECS core needing to know anything about the wire format.
   */
  fun onComponentRemoved(handler: (EntityId, Component) -> Unit) {
    componentRemovedListeners.add(handler)
  }

  /** Adds [systems] after the ones already registered; the order among them is the order they run in. */
  fun registerSystems(systems: Iterable<System>) {
    scheduler.registerAll(systems)
  }

  /** One line per system, in the order they run. */
  fun describeSystems(): String {
    return scheduler.describe()
  }

  val entityCount: Int get() = entities.count
  val systemCount: Int get() = scheduler.systemCount
  val waveCount: Int get() = scheduler.waveCount

  fun systemStats(): List<SystemStats> {
    return scheduler.stats()
  }

  /** Tick-lane messages, leases and other work waiting for the tick thread. */
  val pendingPosts: Int
    get() {
      return owner.pendingPosts
    }

  /** What the systems on the most recent [tick] cost, slowest first. See [SystemScheduler.lastTickBreakdown]. */
  fun lastTickBreakdown(limit: Int = 5): String = scheduler.lastTickBreakdown(limit)

  // ---------------------------------------------------------------- entities
  /** Entities created, destroyed and evicted since start. Written on the tick thread, read by the metrics export. */
  @Volatile
  var created = 0L
    private set

  @Volatile
  var destroyed = 0L
    private set

  @Volatile
  var evicted = 0L
    private set

  /**
   * How many entities carry a [type] component, without creating its store when it has none. Read from any thread by
   * the metrics export: an int that may be a tick stale, which is all a gauge asks for.
   */
  fun componentCount(type: KClass<out Component>): Int {
    return stores[type]?.size ?: 0
  }

  override fun isAlive(id: EntityId): Boolean = owner.requireOwned { entities.isAlive(id) }

  override fun createEntity(configure: World.(EntityId) -> Unit): EntityId = owner.withWorld {
    WorldChanges.record()
    val id = entities.create()
    created++
    configureNewborn(id, configure)
    id
  }

  override fun createEntity(id: EntityId, configure: World.(EntityId) -> Unit): EntityId = owner.withWorld {
    WorldChanges.record()
    entities.create(id)
    created++
    configureNewborn(id, configure)
    id
  }

  /**
   * A system may give the entity it is creating any component, and ask for it: no other system can see the entity
   * before the end of the tick, so there is no ordering for the scheduler to keep.
   */
  private fun configureNewborn(id: EntityId, configure: World.(EntityId) -> Unit) {
    if (undeclaredAccess == UndeclaredAccess.OFF) return this.configure(id)

    val outer = newborn.get()
    newborn.set(id)
    try {
      this.configure(id)
    } finally {
      newborn.set(outer)
    }
  }

  override fun destroy(id: EntityId) {
    owner.requireOwned {
      if (iterating) deferred.add { departNow(id, Departure.DESTROYED) } else departNow(id, Departure.DESTROYED)
    }
  }

  override fun evict(id: EntityId) {
    owner.requireOwned {
      if (iterating) deferred.add { departNow(id, Departure.EVICTED) } else departNow(id, Departure.EVICTED)
    }
  }

  private fun departNow(id: EntityId, asked: Departure) {
    // A node cannot end what another node simulates: its copy only leaves this world.
    val departure = if (isGhostNow(id)) Departure.EVICTED else asked
    if (!entities.destroy(id)) return
    when (departure) {
      Departure.DESTROYED -> destroyed++
      Departure.EVICTED -> evicted++
    }
    // Notify before wiping: listeners (e.g. the vanish-broadcast hook) need to inspect which
    // components the entity still carries and read its last known state.
    for (listener in departureListeners) {
      listener(id, departure)
    }
    for (store in stores.values) {
      // Most of the hundred-odd stores are empty or tiny; skipping the empty ones is a size read.
      if (store.size == 0) continue
      @Suppress("UNCHECKED_CAST")
      (store as ComponentStore<Component>).remove(id)
    }
  }

  // -------------------------------------------------------------- components
  /** Reads first, because the capturing lambda below is a new object on every call, whether the store exists or not. */
  @Suppress("UNCHECKED_CAST")
  internal fun <T : Component> store(type: KClass<T>): ComponentStore<T> {
    val store = stores[type] ?: stores.computeIfAbsent(type) { ComponentStore(type, dirtyLog = dirtyLog) }
    return store as ComponentStore<T>
  }

  override fun <T : Component> add(id: EntityId, component: T): T = owner.requireOwned {
    checkDeclaredFor(id, component::class)
    if (iterating) {
      deferred.add {
        addNow(id, component)
      }
    } else {
      addNow(id, component)
    }
    component
  }

  @Suppress("UNCHECKED_CAST")
  private fun <T : Component> addNow(id: EntityId, component: T) {
    require(entities.isAlive(id)) { "Cannot add component to dead entity $id" }
    val isNew = store(component::class as KClass<T>).set(id, component)
    if (isNew && component is BringsAlong && !isGhostNow(id)) addNow(id, component.companion)
  }

  override fun <T : Component> get(id: EntityId, type: KClass<T>): T? = owner.requireOwned {
    checkDeclaredFor(id, type)
    store(type).get(id)
  }

  @Suppress("UNCHECKED_CAST")
  override fun <T : Component> getOrAdd(id: EntityId, type: KClass<T>, create: () -> T): T {
    return owner.requireOwned {
      get(id, type) ?: awaitingAdd[id to type] as T? ?: addOnce(id, type, create())
    }
  }

  private fun <T : Component> addOnce(id: EntityId, type: KClass<T>, component: T): T {
    if (iterating) awaitingAdd[id to type] = component
    add(id, component)
    if (iterating) deferred.add { awaitingAdd.remove(id to type) }

    return component
  }

  override fun <T : Component> has(id: EntityId, type: KClass<T>): Boolean = owner.requireOwned {
    checkDeclaredFor(id, type)
    store(type).has(id)
  }

  override fun componentsOf(id: EntityId): List<Component> {
    return owner.requireOwned {
      stores.values.mapNotNull { store -> if (store.size == 0) null else store.get(id) }
    }
  }

  override fun <T : Component> remove(id: EntityId, type: KClass<T>): T? = owner.requireOwned {
    checkDeclared(type)
    if (iterating) {
      deferred.add { removeNow(id, type) }
      null
    } else {
      removeNow(id, type)
    }
  }

  override fun <T : Component> getOrThrow(id: EntityId, type: KClass<T>): T {
    return get(id, type) ?: throw ComponentNotFoundException(id, type)
  }

  private fun <T : Component> removeNow(id: EntityId, type: KClass<T>): T? {
    val removed = store(type).remove(id) ?: return null
    if (entities.isAlive(id)) {
      for (listener in componentRemovedListeners) listener(id, removed)
    }
    return removed
  }

  // ------------------------------------------------------------------ queries
  override fun query(vararg types: KClass<out Component>): Query = owner.requireOwned {
    queryOf(types, excluded = if (Ghost::class in types) NO_STORES else onlyGhosts)
  }

  override fun queryWithGhosts(vararg types: KClass<out Component>): Query = owner.requireOwned {
    queryOf(types, excluded = NO_STORES)
  }

  private fun queryOf(types: Array<out KClass<out Component>>, excluded: Array<ComponentStore<out Component>>): Query {
    val joined = Array(types.size) { declaredStoreOf(types[it]) }

    return Query(joined, excluded, isolateFailures = iterating, storeOf = declaredStoreOf)
  }

  /** A field, so that all queries share one function object. */
  private val declaredStoreOf: (KClass<out Component>) -> ComponentStore<out Component> = { type ->
    checkDeclared(type)
    storeErased(type)
  }

  /**
   * Read by every query without a declaration. That is safe while systems run in parallel, because a ghost
   * comes and goes between ticks only.
   */
  private val ghosts: ComponentStore<Ghost> by lazy { store(Ghost::class) }
  private val onlyGhosts: Array<ComponentStore<out Component>> by lazy { arrayOf(ghosts) }

  override fun isGhost(id: EntityId): Boolean = owner.requireOwned {
    isGhostNow(id)
  }

  override fun ghostOwnerOf(id: EntityId): Int? = owner.requireOwned {
    if (ghosts.size == 0) null else ghosts.get(id)?.ownerNodeId
  }

  /** Written by systems of one wave at the same time, hence concurrent. */
  private val owed = java.util.concurrent.ConcurrentLinkedQueue<Owed<Any>>()

  override fun oweToOwner(ghostId: EntityId, due: Any) {
    val ownerNodeId = ghostOwnerOf(ghostId) ?: return

    owed.add(Owed(ghostId, ownerNodeId, due))
  }

  @Suppress("UNCHECKED_CAST")
  override fun <T : Any> takeOwed(type: KClass<T>): List<Owed<T>> = owner.requireOwned {
    val taken = owed.filter { type.isInstance(it.due) }
    owed.removeAll(taken.toSet())

    taken as List<Owed<T>>
  }

  private fun isGhostNow(id: EntityId): Boolean {
    return ghosts.size > 0 && ghosts.has(id)
  }

  override fun <T : Component> each(type: KClass<T>, action: (EntityId, T) -> Unit) = owner.requireOwned {
    checkDeclared(type)
    if (ghosts.size == 0 || type == Ghost::class) {
      store(type).each(action)
    } else {
      store(type).each { id, component -> if (!ghosts.has(id)) action(id, component) }
    }
  }

  /**
   * Resolves a store for an erased `KClass<out Component>` element from [query]'s vararg. The
   * cast is safe: [store] only uses the KClass as a map key and constructor argument, never to
   * enforce `T` at runtime — the same pattern already used in [addNow].
   */
  @Suppress("UNCHECKED_CAST")
  private fun storeErased(type: KClass<out Component>): ComponentStore<out Component> =
    store(type as KClass<Component>)

  private fun checkDeclaredFor(id: EntityId, type: KClass<out Component>) {
    if (undeclaredAccess != UndeclaredAccess.OFF && newborn.get() != id) checkDeclared(type)
  }

  private fun checkDeclared(type: KClass<out Component>) {
    if (undeclaredAccess == UndeclaredAccess.OFF) return

    val system = scheduler.runningSystem() ?: return
    if (type in system.reads || type in system.writes) return

    val problem = "${system.name} touched ${type.simpleName} without declaring it in reads or writes"
    when (undeclaredAccess) {
      UndeclaredAccess.FAIL -> throw IllegalStateException(problem)
      else -> undeclaredAccessLog.emit { held -> LOG.warn { "$problem (+$held more)" } }
    }
  }

  private val undeclaredAccessLog = RateLimitedLog()

  /** The entity the calling thread is creating, see [configureNewborn]. Per thread, because a wave runs in parallel. */
  private val newborn = ThreadLocal<EntityId?>()

  // --------------------------------------------------- deferred structural ops
  override fun defer(block: () -> Unit) {
    if (iterating) {
      deferred.add(block)
    } else {
      block()
    }
  }

  private fun applyDeferred() {
    while (true) {
      val job = deferred.poll() ?: break

      try {
        job()
      } catch (e: Throwable) {
        if (e.isFatal()) throw e
        deferredFailures++
        deferredFailureLog.emit { held -> LOG.error(e) { "A deferred change failed, the rest still apply (+$held more)" } }
      }
    }
  }

  private val deferredFailureLog = RateLimitedLog()

  /** Deferred structural changes that threw, since start. Written on the tick thread, read by the metrics export. */
  @Volatile
  var deferredFailures = 0L
    private set

  // Read by the metrics export as the count of ticks the stage totals above add up over.
  @Volatile
  override var tickCount: Long = 0L
    private set

  override var skippedTime: Float = 0f
    private set

  // -------------------------------------------------------------- tick pipeline
  fun tick(deltaTime: Float, skippedTime: Float = 0f) = owner.withWorld {
    val started = java.lang.System.nanoTime()
    owner.runQueued()        // posted work: tick-lane messages, leases, skill resolutions
    val posted = java.lang.System.nanoTime()
    tickCount++
    this.skippedTime = skippedTime
    iterating = true
    try {
      scheduler.tick(this, deltaTime) // due systems (parallel waves)
    } finally {
      iterating = false
    }
    val scheduled = java.lang.System.nanoTime()
    applyDeferred()          // structural changes emitted by systems

    stageTotals.addAndGet(TickStage.POSTED.ordinal, posted - started)
    stageTotals.addAndGet(TickStage.SYSTEMS.ordinal, scheduled - posted)
    stageTotals.addAndGet(TickStage.DEFERRED.ordinal, java.lang.System.nanoTime() - scheduled)
  }

  /** Wall time each [TickStage] of [tick] has taken since start; one writer, the tick thread. */
  private val stageTotals = AtomicLongArray(TickStage.entries.size)

  fun stageNanos(stage: TickStage): Long {
    return stageTotals.get(stage.ordinal)
  }

  /** Wall time all of [phase]'s systems have taken since start; see [SystemScheduler.phaseNanos]. */
  fun phaseNanos(phase: Phase): Long {
    return scheduler.phaseNanos(phase)
  }

  /** What posted work and leases have cost; see [OwnershipStats]. */
  val ownershipStats: OwnershipStats
    get() {
      return owner.stats
    }

  companion object {
    private val LOG = KotlinLogging.logger { }
    private val NO_STORES = emptyArray<ComponentStore<out Component>>()
  }
}
