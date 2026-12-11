package net.bestia.zone.cluster

import net.bestia.zone.geometry.CellSet
import net.bestia.zone.persistence.Rehydration

/** Brings what belongs to cells, and is no saved entity, into a world that already runs. A den is one. */
interface CellLoader {

  val stage: CellLoadStage
    get() {
      return CellLoadStage.PLACES
    }

  /** Off the tick: this may ask the database. What it returns asks nothing and runs on the tick. */
  fun read(cells: CellSet): Rehydration
}
