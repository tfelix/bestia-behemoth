package net.bestia.zone.cluster

import net.bestia.zone.world.stream.ChunkEditJournal
import net.bestia.zone.ecs.core.World
import net.bestia.zone.geometry.CellSet
import net.bestia.zone.geometry.CellStore
import net.bestia.zone.identity.ecs.Account
import net.bestia.zone.movement.ecs.Position
import net.bestia.zone.persistence.EntityWriteBehind
import net.bestia.zone.persistence.Persistent
import net.bestia.zone.util.EntityId
import org.springframework.stereotype.Component

/**
 * Takes the entities of cells out of this node's world and empties the [CellStore]s, for cells the node gives up. The counterpart of the boot
 * loaders: what is saved comes back when a node loads the cell, what is derived from the world is raised again.
 */
@Component
class CellUnload(
  private val writeBehind: EntityWriteBehind,
  private val worldCells: WorldCells,
  private val stores: List<CellStore>,
  private val terrainEdits: ChunkEditJournal,
  private val residents: List<CellResidents>,
) {

  /**
   * @param saved entities whose state was queued for writing before they left
   * @param evicted every entity that left, saved or not
   * @param played entities of a player, which stay: they change nodes by handoff, not through the database
   */
  data class Result(val saved: Int, val evicted: Int, val played: Int)

  /** On the tick. The writes are only queued: wait for them before another node loads the cells. */
  fun unload(world: World, cells: CellSet): Result {
    val (played, leaving) = entitiesIn(world, cells).partition { world.has(it, Account::class) }
    val saved = leaving.filter { world.has(it, Persistent::class) }

    writeBehind.persist(world, saved)
    // Not remembered as written: an entity that comes back to this node is a new one to the write-behind.
    writeBehind.forget(saved)
    val unplaced = residents.flatMap { it.takeOut(world) { at -> worldCells.of(at) in cells } }
    (leaving + unplaced).forEach(world::evict)
    stores.forEach { it.unload(cells) }
    // After the stores: held water commits into terrain edits as it is let go. The edits themselves stay in
    // memory, a node also streams terrain it does not simulate.
    terrainEdits.flushDirty()

    return Result(saved.size, leaving.size + unplaced.size, played.size)
  }

  private fun entitiesIn(world: World, cells: CellSet): List<EntityId> {
    val found = ArrayList<EntityId>()
    world.query(Position::class).each { id ->
      if (worldCells.of(get<Position>().toVec3L()) in cells) found.add(id)
    }

    return found
  }
}
