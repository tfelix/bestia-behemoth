package net.bestia.zone.persistence

import net.bestia.zone.ecs.core.ComponentClassSet
import net.bestia.zone.ecs.core.Phase
import net.bestia.zone.ecs.core.System
import net.bestia.zone.ecs.core.World
import net.bestia.zone.util.EntityId

import org.springframework.stereotype.Component as SpringComponent

/**
 * Persists-then-removes entities tagged [PersistAndRemove] (added on disconnect). The snapshot is taken
 * here, before the destroy; the write goes through [EntityWriteBehind], off the tick and in order with
 * every other write about the same owner.
 */
@SpringComponent
class PersistAndRemoveSystem(
  private val writeBehind: EntityWriteBehind,
  private val metrics: PersistenceMetrics = PersistenceMetrics(),
) : System {
  override val phase = Phase.PERSIST

  override val reads: ComponentClassSet = setOf(PersistAndRemove::class) + writeBehind.reads

  override fun update(world: World, deltaTime: Float) {
    val toRemove = world.query(PersistAndRemove::class).map { id -> id }
    if (toRemove.isEmpty()) return

    persistAndRemove(world, toRemove)
  }

  /** For a caller that cannot wait for the next tick. On the tick thread: the writes are queued when this returns. */
  fun persistAndRemove(world: World, ids: Collection<EntityId>) {
    metrics.leaving(ids.size)
    writeBehind.persist(world, ids)
    ids.forEach(world::destroy)
  }
}
