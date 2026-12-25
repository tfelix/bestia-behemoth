package net.bestia.zone.ecs.core

import net.bestia.zone.util.EntityId

import kotlin.reflect.KClass

/**
 * The entities and components, as gameplay code sees them: systems, tick-lane handlers, and the block of a
 * [WorldView] scope. Only the thread that has the world may call it, see [WorldOwnership]; the engine side
 * (ticking, binding, listeners) is [EcsWorld].
 */
interface World {
  /** Ticks since the world was created, for "not before a while from now" without a wall clock. */
  val tickCount: Long

  /**
   * Seconds the engine dropped just before this tick instead of replaying them, 0 on a tick that ran on time.
   *
   * Dropping is what stops one overrun from snowballing, and nearly everything can afford the world running slow
   * for a moment. Whatever a client extrapolates on its own clock cannot: the client is already that far along, so
   * a system that leaves this out falls behind every client watching it.
   */
  val skippedTime: Float

  fun isAlive(id: EntityId): Boolean

  /** Creates an entity and runs [configure] on it, typically a batch of [add]s. */
  fun createEntity(configure: World.(EntityId) -> Unit): EntityId

  /** Like [createEntity], but keeps a persisted entity's id. Throws if [id] is already alive. */
  fun createEntity(id: EntityId, configure: World.(EntityId) -> Unit): EntityId

  /** Deferred while systems iterate, like [add] and [remove]. */
  fun destroy(id: EntityId)

  /**
   * Takes the entity out of this world although it lives on, in another node's world. Unlike [destroy] it is
   * no death and no vanish. Deferred while systems iterate.
   */
  fun evict(id: EntityId)

  fun <T : Component> get(id: EntityId, type: KClass<T>): T?

  fun <T : Component> getOrThrow(id: EntityId, type: KClass<T>): T

  fun <T : Component> has(id: EntityId, type: KClass<T>): Boolean

  /** Every component on [id], for diagnostics like bug reports. Not for systems: it skips their declared access. */
  fun componentsOf(id: EntityId): List<Component>

  /** A freshly created component starts dirty (see [DirtyTracked]), so adding one already queues it for sync. */
  fun <T : Component> add(id: EntityId, component: T): T

  /**
   * The component of [id], made by [create] if it has none. While systems iterate it is stored at the end of the tick
   * like any [add], but until then every further call already returns the same one.
   */
  fun <T : Component> getOrAdd(id: EntityId, type: KClass<T>, create: () -> T): T

  /** Returns null while systems iterate, because the removal is deferred. */
  fun <T : Component> remove(id: EntityId, type: KClass<T>): T?

  /** Never yields a [Ghost]: what another node simulates is not this node's to change. */
  fun query(vararg types: KClass<out Component>): Query

  /** Whether [id] is a [Ghost]. A system may ask without declaring the component. */
  fun isGhost(id: EntityId): Boolean

  /** The node that simulates [id], or null for an entity of this node. Needs no declaration, as [isGhost]. */
  fun ghostOwnerOf(id: EntityId): Int?

  /**
   * Leaves [due] for the node that simulates the ghost [ghostId]; nothing happens for an entity of this node.
   * For an effect that only that node can apply. From any system, with no declaration.
   */
  fun oweToOwner(ghostId: EntityId, due: Any)

  /** Hands over what [oweToOwner] collected of one type, each with its ghost and the ghost's owner node. */
  fun <T : Any> takeOwed(type: KClass<T>): List<Owed<T>>

  /** As [query], with the copies of other nodes' entities among the rows. Read them, do not write to them. */
  fun queryWithGhosts(vararg types: KClass<out Component>): Query

  /** Visits every `(entity, component)` pair currently stored for [type], no [Ghost] among them. */
  fun <T : Component> each(type: KClass<T>, action: (EntityId, T) -> Unit)

  /** Runs [block] now, or at the next safe sync point if systems are iterating. */
  fun defer(block: () -> Unit)

  /** Runs [task] on the tick thread between two ticks, after the current tick and its sync have finished. */
  fun post(task: World.() -> Unit)
}

/** Runs [block] against [id] if it is alive, or returns null. The tick-side twin of [WorldView.modify]. */
inline fun <T> World.modify(id: EntityId, block: World.(EntityId) -> T): T? {
  return if (isAlive(id)) block(id) else null
}

inline fun <reified T : Component> World.getOrThrow(id: EntityId): T {
  return getOrThrow(id, T::class)
}

/**
 * Gets [T] on [id], creating it with [default] if missing, then mutates it in [block]. The component's own
 * setters mark it dirty, so no change flag is needed.
 */
inline fun <reified T : Component> World.update(id: EntityId, noinline default: () -> T, block: (T) -> Unit) {
  if (!isAlive(id)) {
    return
  }

  block(getOrAdd(id, T::class, default))
}
