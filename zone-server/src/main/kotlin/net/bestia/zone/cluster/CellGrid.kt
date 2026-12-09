package net.bestia.zone.cluster

import net.bestia.worldgen.core.WorldConfig
import net.bestia.zone.geometry.Vec3L
import net.bestia.zone.world.stream.ChunkCoords

/**
 * The fixed squares of ground a cluster node owns. Which node simulates an entity follows from the cell its
 * position lies in, so every spelling of a place across the world seam must name the same cell.
 *
 * A cell is a whole number of chunk columns. Terrain edits, structures and the chunk stream are kept per chunk,
 * and a chunk that lay in two cells would have two owners.
 *
 * Saved rows name their cell. After a change of [cellChunks] the world has to run once on a single node, which
 * loads every row and writes its cell again.
 */
class CellGrid(private val config: WorldConfig, private val cellChunks: Int = CELL_CHUNKS) {

  private val chunksAcross: Int = Math.ceil(config.widthMetres / config.chunkExtent).toInt()
  private val chunksDown: Int = Math.ceil(config.heightMetres / config.chunkExtent).toInt()

  val cellsAcross: Int = Math.ceilDiv(chunksAcross, cellChunks)
  val cellsDown: Int = Math.ceilDiv(chunksDown, cellChunks)

  val cellCount: Int
    get() {
      return cellsAcross * cellsDown
    }

  fun cellOf(position: Vec3L): Int {
    val chunk = ChunkCoords.chunkOf(config, position)

    return cellOfColumn(chunk.x, chunk.y)
  }

  fun cellOfColumn(chunkX: Int, chunkY: Int): Int {
    val cellX = cellAlong(chunkX, chunksAcross, config.wrapX)
    val cellY = cellAlong(chunkY, chunksDown, config.wrapY)

    return cellY * cellsAcross + cellX
  }

  /** The chunk columns of [cell], as they are spelled inside the world. The last cell of an axis may be narrower. */
  fun columnsOf(cell: Int): Columns {
    require(cell in 0 until cellCount) { "Cell $cell is outside the grid of $cellCount cells" }
    val cellX = cell % cellsAcross
    val cellY = cell / cellsAcross

    return Columns(
      xs = cellX * cellChunks..minOf((cellX + 1) * cellChunks, chunksAcross) - 1,
      ys = cellY * cellChunks..minOf((cellY + 1) * cellChunks, chunksDown) - 1,
    )
  }

  /** Clamped on an axis that does not wrap, so a place past its edge still has an owner. */
  private fun cellAlong(chunk: Int, chunks: Int, wraps: Boolean): Int {
    val inside = if (wraps) Math.floorMod(chunk, chunks) else chunk.coerceIn(0, chunks - 1)

    return inside / cellChunks
  }

  data class Columns(val xs: IntRange, val ys: IntRange)

  companion object {
    /** About 2 km with 32 m chunks: small enough that moving one cell to another node moves little. */
    const val CELL_CHUNKS = 64
  }
}
