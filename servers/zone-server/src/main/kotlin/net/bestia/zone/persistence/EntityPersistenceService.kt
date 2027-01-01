package net.bestia.zone.persistence

import io.github.oshai.kotlinlogging.KotlinLogging
import net.bestia.zone.ecs.core.ComponentClassSet
import net.bestia.zone.ecs.core.TickBuckets
import net.bestia.zone.ecs.core.World
import net.bestia.zone.util.EntityId
import org.springframework.stereotype.Service

/**
 * Saves every live [Persistent] entity once per interval, and deletes the rows of the ones that are gone.
 *
 * Runs where the world may be read - on the tick from [EntityPersistenceSystem], or at shutdown. Snapshots
 * are taken there; [EntityWriteBehind] writes them on the DB executor and skips what has not changed.
 *
 * Takes the [World] per call rather than injecting it, so the system can use this without a bean cycle.
 */
@Service
class EntityPersistenceService(
  private val writeBehind: EntityWriteBehind,
  private val asyncJobExecutor: AsyncJobExecutor,
  private val deletionQueue: PersistedEntityDeletionQueue,
  private val persistedEntityRepository: PersistedEntityRepository,
  private val statusEffectPersistenceService: EntitySidecar,
  private val metrics: PersistenceMetrics = PersistenceMetrics(),
  private val firstSaves: FirstSaves = FirstSaves(),
) {

  /** What a sweep reads, see [EntityWriteBehind.reads]. */
  val reads: ComponentClassSet
    get() {
      return writeBehind.reads
    }

  /**
   * Saves the share of entities due on this [sweep], so one interval spreads the whole population over its sweeps,
   * and the new ones among [firstSaves].
   */
  fun syncDue(world: World, sweep: Long, sweepsPerInterval: Long) {
    val due = ArrayList<EntityId>()

    metrics.swept({ due.size }) {
      pruneRemovedEntities()

      world.query(Persistent::class).each { id ->
        if (TickBuckets.isDue(sweep, id, sweepsPerInterval)) due.add(id)
      }
      firstSaves.takeDue().filterTo(due) { world.has(it, Persistent::class) }

      if (due.isNotEmpty()) {
        writeBehind.persist(world, due, onlyChanged = true, isRepeated = true)
      }
    }
  }

  /** Saves every entity that changed since it was last saved. At shutdown, and for tests. */
  fun syncAll(world: World) {
    pruneRemovedEntities()

    val ids = world.query(Persistent::class).map { id -> id }

    writeBehind.persist(world, ids, onlyChanged = true)
    LOG.debug { "Entity persistence sync queued ${ids.size} entities" }
  }

  /** Deletes the rows of entities that have been permanently removed from the world. */
  private fun pruneRemovedEntities() {
    val removed = deletionQueue.drainAll()
    if (removed.isEmpty()) {
      return
    }
    writeBehind.forget(removed)

    // On the shared row key, so the delete lands after any write of the same rows queued before it.
    val submitted = asyncJobExecutor.trySubmit(EntitySnapshot.SHARED_WRITE_KEY) {
      try {
        persistedEntityRepository.deleteAllByEntityIdIn(removed)
        statusEffectPersistenceService.deleteFor(removed)
        LOG.debug { "Pruned ${removed.size} persisted row(s) for removed entities" }
      } catch (e: Exception) {
        LOG.error(e) { "Failed to prune ${removed.size} persisted row(s) for removed entities, trying again: ${e.message}" }
        // Rows left behind would come back as entities at the next boot: a dead mob alive, a looted item twice.
        removed.forEach(deletionQueue::enqueue)
      }
    }

    metrics.deletions(removed.size, submitted)
    // Back on the queue, or the rows of these entities would stay in the database for good.
    if (!submitted) removed.forEach(deletionQueue::enqueue)
  }

  companion object {
    private val LOG = KotlinLogging.logger { }
  }
}
