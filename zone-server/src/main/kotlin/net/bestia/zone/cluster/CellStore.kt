package net.bestia.zone.cluster

import net.bestia.zone.geometry.CellSet

/** State saved per place that a node holds in memory only for the cells it owns. */
interface CellStore {

  /**
   * Forgets what lies in [cells], which the node gives up. Nothing saved is deleted: the node that loads the
   * cells reads it again. On the tick.
   */
  fun unload(cells: CellSet)
}
