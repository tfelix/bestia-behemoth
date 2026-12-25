package net.bestia.zone.persistence

import net.bestia.zone.ecs.core.ComponentClassSet
import net.bestia.zone.ecs.core.World
import net.bestia.zone.geometry.CellSet
import net.bestia.zone.util.EntityId

/**
 * Serializable, component-free snapshot of a persistable entity. Produced with the
 * world to itself (so it must copy out plain values, never hold a live component reference)
 * and written to storage off the tick thread.
 */
interface EntitySnapshot {
  val entityId: EntityId

  /**
   * Writes sharing a key run in the order they were taken, see [EntityWriteBehind]. Rows of the shared
   * entity table share one key, so a delete can never overtake a write queued before it.
   */
  val writeKey: Any
    get() {
      return SHARED_WRITE_KEY
    }

  companion object {
    val SHARED_WRITE_KEY = ServerJobKey("persisted-entity-rows")
  }
}

/**
 * Strategy for persisting and reloading one *kind* of entity (mob, dropped item,
 * master, ...). Concrete persisters are Spring beans collected as
 * `List<EntityPersister>` (the same bean-list mechanism the ECS uses for systems).
 *
 * ### Threading contract
 * - [supports] and [snapshot] are always invoked while the caller holds the world
 *   lock (inside a `world.read {}` block or on the tick thread). They must only read
 *   component state and must not perform any I/O.
 * - [persist] and [load] run off the tick thread and may hit the database.
 *
 * Reconstruction reuses the existing entity spawners and re-derives static stats from
 * templates, so a snapshot only needs to carry mutable state (position, current HP, ...).
 */
interface EntityPersister {
  /** Stable key identifying this persister; stored on the entity row to route loading. */
  val kind: String

  /** Whether entities of this kind are rehydrated into the world at server startup. */
  val loadsAtStartup: Boolean

  /** The component types [supports] and [snapshot] read. A system that persists entities declares them. */
  val reads: ComponentClassSet

  /** True if this persister is responsible for the given live entity. Called with the world to itself. */
  fun supports(world: World, id: EntityId): Boolean

  /** Snapshots the entity into a serializable record. Called with the world to itself; return null to skip. */
  fun snapshot(world: World, id: EntityId): EntitySnapshot?

  /**
   * Persists a batch of snapshots produced by this persister. Runs off the tick thread. A snapshot whose
   * epoch in [epochs] is below the one stored is left out: another node owns that entity now.
   */
  fun persist(snapshots: List<EntitySnapshot>, epochs: SnapshotEpochs = SnapshotEpochs.NONE)

  /** Rehydrates the persisted entities of this kind that were saved in [cells] into [world]. */
  fun load(world: World, cells: CellSet)

  /**
   * The saved entities of [cells], for a world that already runs. Off the tick: this asks the database.
   * [load] may do more, such as writes that belong to a boot.
   */
  fun read(cells: CellSet): Rehydration
}
