package net.bestia.zone.cluster

import net.bestia.zone.geometry.CellSet
import org.springframework.stereotype.Component

/**
 * The cells this node simulates. Everything a node loads for an area asks here, so there is one place that
 * decides what the node owns.
 */
@Component
class OwnedCells {

  /** One node owns the whole world until cells are handed out between nodes. */
  fun current(): CellSet {
    return CellSet.All
  }
}
