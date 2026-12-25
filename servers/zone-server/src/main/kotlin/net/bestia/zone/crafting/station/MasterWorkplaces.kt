package net.bestia.zone.crafting.station

import net.bestia.zone.ecs.core.World
import net.bestia.zone.identity.ecs.Master
import net.bestia.zone.movement.ecs.Position
import net.bestia.zone.prop.PlayerStructureRegistry
import net.bestia.zone.prop.StructureEntry
import net.bestia.zone.prop.station.WorkAssignment
import net.bestia.zone.util.EntityId
import java.time.Clock
import org.springframework.stereotype.Component

/**
 * Which of their own stations a master works: one at a time, like a bestia. It is the one they queued at last, and
 * once that has nothing left for them, the nearest one in reach.
 */
@Component
class MasterWorkplaces(
  private val structures: PlayerStructureRegistry,
  private val workers: StationWorkers,
  private val work: StationWork,
  private val states: StationStateSender,
  private val clock: Clock = Clock.systemUTC(),
) {

  /** Finds work for every master that has none, and takes it off those whose station no longer needs them. */
  fun settle(world: World) {
    val masters = world.query(Master::class).map { id -> id to get<Master>().masterId }

    masters.forEach { (entityId, masterId) -> settle(world, entityId, masterId) }
  }

  private fun settle(world: World, masterEntityId: EntityId, masterId: Long) {
    val workplaceId = world.get(masterEntityId, WorkAssignment::class)?.structureId
    val waiting = structures.waitingForOwner(masterId)
    val current = waiting.firstOrNull { it.id == workplaceId }
    if (current != null && workers.isInReach(world, masterEntityId, current) && !isBlocked(current)) return

    // A blocked station is better than none, so its owner is told what is wrong, but not better than another one.
    val others = waiting.filter { it.id != workplaceId && (current == null || !isBlocked(it)) }
    val next = nearestOf(world, masterEntityId, others)
    if (next != null) {
      turnTo(world, masterEntityId, next)
    } else if (workplaceId != null && current == null) {
      world.remove(masterEntityId, WorkAssignment::class)
    }
  }

  /** Puts the master to work at [station], away from any other. */
  fun turnTo(world: World, masterEntityId: EntityId, station: StructureEntry) {
    val formerId = world.get(masterEntityId, WorkAssignment::class)?.structureId
    if (formerId == station.id) return

    world.add(masterEntityId, WorkAssignment(station.id, station.position))
    // Once the new assignment has landed: what both stations wait for is read off it.
    world.defer {
      listOfNotNull(station.id, formerId).mapNotNull(structures::of).forEach { states.send(world, it) }
    }
  }

  private fun nearestOf(world: World, masterEntityId: EntityId, stations: List<StructureEntry>): StructureEntry? {
    val at = world.get(masterEntityId, Position::class)?.toVec3L() ?: return null

    return stations
      // The body of a player who lost the connection stands on for a while, but does not work.
      .filter { workers.workerOf(world, it) == masterEntityId && workers.isInReach(world, masterEntityId, it) }
      .minWithOrNull(compareBy({ isBlocked(it) }, { it.position.distance(at) }))
  }

  /** A fire that is out, or an item beyond their skill: it waits for the master to do something about it. */
  private fun isBlocked(station: StructureEntry): Boolean {
    return !station.canWorkAt(clock.instant()) || work.peek(station.id)?.pause == StationPause.CANNOT_CRAFT
  }
}
