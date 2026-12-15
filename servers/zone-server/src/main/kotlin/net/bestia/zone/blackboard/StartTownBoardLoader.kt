package net.bestia.zone.blackboard

import net.bestia.zone.cluster.CellLoader
import net.bestia.zone.cluster.OwnedCells
import net.bestia.zone.geometry.CellSet
import net.bestia.zone.persistence.Rehydration
import org.springframework.stereotype.Component

/** Raises the quest board beside each start town's market hall. A board a player built comes with its structure. */
@Component
class StartTownBoardLoader(
  private val startTownBoards: StartTownBoards,
  private val boards: Blackboards,
  private val ownedCells: OwnedCells,
) : CellLoader {

  /** The spots are found on the tick: they are asked of the terrain. */
  override fun read(cells: CellSet): Rehydration {
    return Rehydration { world ->
      startTownBoards.spots().filter { ownedCells.owns(it, cells) }.forEach { boards.raise(world, it, structureId = null) }
    }
  }
}
