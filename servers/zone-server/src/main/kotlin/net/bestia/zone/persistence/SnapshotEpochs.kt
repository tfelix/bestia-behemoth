package net.bestia.zone.persistence

import net.bestia.zone.util.EntityId

/** The [EntityEpoch] each entity of a write had when its snapshot was taken. Only the ones above zero are held. */
data class SnapshotEpochs(private val byEntity: Map<EntityId, Long>) {

  fun of(entityId: EntityId): Long {
    return byEntity[entityId] ?: 0L
  }

  companion object {
    val NONE = SnapshotEpochs(emptyMap())
  }
}
