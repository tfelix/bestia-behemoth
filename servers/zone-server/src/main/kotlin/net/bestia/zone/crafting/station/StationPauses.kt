package net.bestia.zone.crafting.station

import net.bestia.zone.ai.ecs.WorkplacePauses
import net.bestia.zone.ecs.core.World
import net.bestia.zone.prop.StructureEntry
import net.bestia.zone.prop.station.WorkAssignment
import org.springframework.stereotype.Component

@Component
class StationPauses(
  private val work: StationWork,
  private val workers: StationWorkers,
) : WorkplacePauses {

  override fun waitsForMaster(structureId: Long): Boolean {
    return work.peek(structureId)?.pause in StationPause.LASTING
  }

  /**
   * Why nobody works [station]'s queue, or NONE while somebody does. [StationWork] only knows it for a station with
   * a worker at it; for any other it follows from where the worker is.
   */
  fun of(world: World, station: StructureEntry): StationPause {
    if (station.queue.isEmpty()) return StationPause.NONE
    if (station.waitsForCrafter) return StationPause.NO_FREE_CRAFTER

    val workerId = workers.workerOf(world, station) ?: return StationPause.WORKER_OFFLINE
    val workplaceId = world.get(workerId, WorkAssignment::class)?.structureId

    return when {
      workplaceId == station.id -> work.peek(station.id)?.pause ?: StationPause.NONE
      !workers.isInReach(world, workerId, station) -> StationPause.WORKER_AWAY
      workplaceId != null -> StationPause.WORKER_BUSY
      else -> StationPause.NONE
    }
  }
}
