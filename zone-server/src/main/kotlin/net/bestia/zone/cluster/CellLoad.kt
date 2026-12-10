package net.bestia.zone.cluster

import net.bestia.zone.geometry.CellSet
import net.bestia.zone.persistence.EntityPersister
import net.bestia.zone.persistence.Rehydration
import net.bestia.zone.util.inClassNameOrder
import org.springframework.stereotype.Component

/**
 * Brings the saved entities of cells into a world that already runs. In two steps, because the tick may not
 * wait for the database: [read] off the tick, then the result on the tick.
 */
@Component
class CellLoad(
  foundPersisters: List<EntityPersister>,
) {

  private val persisters = foundPersisters.inClassNameOrder().filter { it.loadsAtStartup }

  /** Off the tick. Wait for the writes of the node that gave the cells up before calling this. */
  fun read(cells: CellSet): Rehydration {
    val read = persisters.map { it.read(cells) }

    return Rehydration { world -> read.forEach { it.into(world) } }
  }
}
