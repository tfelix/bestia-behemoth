package net.bestia.zone.cluster

import net.bestia.zone.geometry.CellSet
import net.bestia.zone.persistence.EntityPersister
import net.bestia.zone.persistence.Rehydration
import net.bestia.zone.util.inClassNameOrder
import org.springframework.stereotype.Component

/**
 * Brings what belongs to cells into a world that already runs. In two steps, because the tick may not
 * wait for the database: [read] off the tick, then the result on the tick.
 */
@Component
class CellLoad(
  foundPersisters: List<EntityPersister>,
  private val loaders: List<CellLoader>,
) {

  private val persisters = foundPersisters.inClassNameOrder().filter { it.loadsAtStartup }

  /** Off the tick. Wait for the writes of the node that gave the cells up before calling this. */
  fun read(cells: CellSet): Rehydration {
    val read = stage(CellLoadStage.TERRAIN, cells) + stage(CellLoadStage.PLACES, cells) +
        persisters.map { it.read(cells) } + stage(CellLoadStage.AFTER_ENTITIES, cells)

    return Rehydration { world -> read.forEach { it.into(world) } }
  }

  private fun stage(stage: CellLoadStage, cells: CellSet): List<Rehydration> {
    return loaders.filter { it.stage == stage }.map { it.read(cells) }
  }
}
