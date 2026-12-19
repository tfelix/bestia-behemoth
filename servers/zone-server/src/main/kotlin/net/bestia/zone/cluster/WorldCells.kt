package net.bestia.zone.cluster

import net.bestia.zone.geometry.UndividedGround
import net.bestia.zone.geometry.Vec3L
import net.bestia.zone.world.WorldService
import org.springframework.stereotype.Component

/** The cell grid of the loaded world. Usable once the world is loaded. */
@Component
class WorldCells(
  private val worldService: WorldService,
) {

  private val grid by lazy { CellGrid(worldService.config) }

  val count: Int
    get() {
      return grid.cellCount
    }

  fun of(position: Vec3L): Int {
    return grid.cellOf(position)
  }

  fun ofColumn(chunkX: Int, chunkY: Int): Int {
    return grid.cellOfColumn(chunkX, chunkY)
  }

  fun touching(ground: UndividedGround.Ground): Set<Int> {
    return grid.cellsTouching(ground)
  }

  fun neighboursOf(cell: Int): Set<Int> {
    return grid.neighboursOf(cell)
  }

  fun columnsOf(cell: Int): CellGrid.Columns {
    return grid.columnsOf(cell)
  }
}
