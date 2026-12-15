package net.bestia.zone.persistence

import io.github.oshai.kotlinlogging.KotlinLogging
import jakarta.persistence.LockModeType
import org.springframework.data.jpa.repository.Lock
import org.springframework.data.jpa.repository.Query
import org.springframework.data.repository.query.Param
import net.bestia.zone.geometry.CellSet
import org.springframework.data.jpa.repository.EntityGraph
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.stereotype.Repository

@Repository
interface PersistedEntityRepository : JpaRepository<PersistedEntity, Long> {

  /** All persisted entities of a kind, eagerly fetching their component blobs for reload. */
  @EntityGraph(attributePaths = ["components"])
  fun findAllByKind(kind: String): List<PersistedEntity>

  @EntityGraph(attributePaths = ["components"])
  fun findAllByKindAndCellIn(kind: String, cells: Collection<Int>): List<PersistedEntity>

  /** [findAllByEntityIdIn], holding the rows until the transaction ends: for a write that first compares epochs. */
  @Lock(LockModeType.PESSIMISTIC_WRITE)
  @Query("select e from PersistedEntity e where e.entityId in :entityIds")
  fun lockAllByEntityIdIn(@Param("entityIds") entityIds: Collection<Long>): List<PersistedEntity>

  /** Existing rows for the given live entity ids, used to upsert during a sync cycle. */
  @EntityGraph(attributePaths = ["components"])
  fun findAllByEntityIdIn(entityIds: Collection<Long>): List<PersistedEntity>
}

/**
 * The row each snapshot is written to, new where none is stored yet, with the snapshot's epoch on it. A
 * snapshot below its row's epoch gets no row: another node has saved the entity since.
 */
fun PersistedEntityRepository.rowsToWrite(
  kind: String,
  snapshots: List<EntitySnapshot>,
  epochs: SnapshotEpochs,
): List<Pair<EntitySnapshot, PersistedEntity>> {
  val stored = lockAllByEntityIdIn(snapshots.map { it.entityId }).associateBy { it.entityId }

  return snapshots.mapNotNull { snapshot ->
    val row = stored[snapshot.entityId] ?: PersistedEntity(entityId = snapshot.entityId, kind = kind)
    val epoch = epochs.of(snapshot.entityId)
    if (row.epoch > epoch) {
      STALE_LOG.warn { "Not saving $kind ${snapshot.entityId} at epoch $epoch: another node saved it at ${row.epoch}" }
      return@mapNotNull null
    }
    row.epoch = epoch
    snapshot to row
  }
}

private val STALE_LOG = KotlinLogging.logger { }

/** The rows of a kind that [cells] asks for. */
fun PersistedEntityRepository.findAllByKindWithin(kind: String, cells: CellSet): List<PersistedEntity> {
  return when (cells) {
    CellSet.All -> findAllByKind(kind)
    is CellSet.Of -> findAllByKindAndCellIn(kind, cells.cells)
  }
}

/**
 * Every persisted entity of a kind, e.g. clearing stale ward entities when the world is recreated.
 *
 * Deliberately not a `@Query("DELETE FROM ...")` bulk statement: that bypasses the persistence
 * context entirely, so it never cascades to the child [PersistedComponent] rows and fails the
 * `fk_component_entity` foreign key the moment any matching entity actually has component blobs.
 * Going through [JpaRepository.deleteAll] instead loads the entities (with [findAllByKind]'s
 * `components` graph) and deletes them the normal JPA way, which does cascade.
 */
fun PersistedEntityRepository.deleteAllByKind(kind: String) {
  deleteAll(findAllByKind(kind))
}

/**
 * Every persisted entity with one of the given ids, e.g. pruning the rows of entities that have been
 * permanently removed from the world.
 *
 * This was a `@Modifying @Query("DELETE FROM PersistedEntity e WHERE e.entityId IN :entityIds")`, and it
 * had exactly the bug [deleteAllByKind] above is written to avoid - it just took longer to notice, because
 * this is the path a *mob death* takes rather than a world recreation. Every mob row has a component blob,
 * so the bulk statement failed `fk_component_entity` the first time anything died. That throw came out of
 * `EntityPersistenceService.pruneRemovedEntities`, which runs *first* in a sync cycle and whose caller
 * swallows the exception - so from the first death onwards, every persistence sync aborted before writing
 * anything at all, and the drained ids were lost with it.
 */
fun PersistedEntityRepository.deleteAllByEntityIdIn(entityIds: Collection<Long>) {
  if (entityIds.isEmpty()) {
    return
  }

  deleteAll(findAllByEntityIdIn(entityIds))
}
