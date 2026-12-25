package net.bestia.zone.persistence

import net.bestia.zone.ecs.core.World
import net.bestia.zone.util.EntityId

/** The [EntityEpoch] each entity of a write had when its snapshot was taken. Only the ones above zero are held. */
data class SnapshotEpochs(private val byEntity: Map<EntityId, Long>) {

  fun of(entityId: EntityId): Long {
    return byEntity[entityId] ?: 0L
  }

  /** Puts them back on the entities that came into [world] from their rows. */
  fun resumeIn(world: World) {
    byEntity.forEach { (id, epoch) ->
      if (world.isAlive(id)) EntityEpoch.resume(world, id, epoch)
    }
  }

  companion object {
    val NONE = SnapshotEpochs(emptyMap())

    fun storedIn(rows: List<PersistedEntity>): SnapshotEpochs {
      return SnapshotEpochs(rows.filter { it.epoch > 0L }.associate { it.entityId to it.epoch })
    }
  }
}
