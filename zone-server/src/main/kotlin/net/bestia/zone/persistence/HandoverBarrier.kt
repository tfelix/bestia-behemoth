package net.bestia.zone.persistence

import net.bestia.zone.ecs.core.World
import net.bestia.zone.util.EntityId
import org.springframework.stereotype.Service

/**
 * Before entities leave this node, everything this node still wants to write about them must be in the
 * database. Otherwise a late write lands after the new owner's first save.
 */
@Service
class HandoverBarrier(
  private val writeBehind: EntityWriteBehind,
  private val asyncJobExecutor: AsyncJobExecutor,
) {

  /** On the tick, once the entities are frozen: queues their last save from this node. */
  fun saveBeforeLeaving(world: World, ids: Collection<EntityId>) {
    writeBehind.persist(world, ids)
    writeBehind.forget(ids)
  }

  /**
   * Off the tick. Waits for every write queued on this node so far, whatever its key: writes about one
   * player are queued under many keys, and four workers are quick to wait for.
   *
   * @return false when a write may still be on its way. The entities must not leave then.
   */
  fun awaitWritten(timeoutSeconds: Long = 10L): Boolean {
    return asyncJobExecutor.awaitAllPending(timeoutSeconds)
  }
}
