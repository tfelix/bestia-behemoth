package net.bestia.zone.cluster

import net.bestia.worldgen.core.WorldConfig
import net.bestia.zone.geometry.Vec3L
import net.bestia.zone.world.stream.ChunkCoords

/**
 * The fixed squares of ground a cluster node owns. Which node simulates an entity follows from the cell its
 * position lies in, so every spelling of a place across the world seam must name the same cell.
 */
class CellGrid(private val config: WorldConfig, private val cellMetres: Double = CELL_METRES) {

  val cellsAcross: Int = Math.ceil(config.widthMetres / cellMetres).toInt()
  val cellsDown: Int = Math.ceil(config.heightMetres / cellMetres).toInt()

  val cellCount: Int
    get() {
      return cellsAcross * cellsDown
    }

  fun cellOf(position: Vec3L): Int {
    val inside = ChunkCoords.insideWorld(config, position)
    val cellX = cellAlong(inside.x, cellsAcross)
    val cellY = cellAlong(inside.y, cellsDown)

    return cellY * cellsAcross + cellX
  }

  /** Clamped, so a position past the edge of an axis that does not wrap still has an owner. */
  private fun cellAlong(positionUnits: Long, cells: Int): Int {
    val metres = positionUnits * ChunkCoords.VOXELS_PER_POSITION_UNIT * config.voxelSize
    val cell = Math.floor(metres / cellMetres).toInt()

    return cell.coerceIn(0, cells - 1)
  }

  companion object {
    /** Small enough that moving one cell to another node moves little, see the cluster plan. */
    const val CELL_METRES = 2_000.0
  }
}
