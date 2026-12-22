package net.bestia.zone.cartography.render

import net.bestia.worldgen.vector.Aabb
import kotlin.math.ceil
import kotlin.math.floor

/**
 * [CoverWarp] for every pixel of a tile. Up to [MAX_LATTICE_METRES_PER_PIXEL] it is evaluated on a lattice of
 * the world and read between its points, which moves an edge by less than a pixel and saves most of the noise.
 */
internal class CoverWarpField(private val worldSeed: Long, bounds: Aabb, metresPerPixel: Double) {

  private val isPerPixel = metresPerPixel > MAX_LATTICE_METRES_PER_PIXEL
  private val firstX = floor(bounds.minX / STEP_METRES).toLong()
  private val firstY = floor(bounds.minY / STEP_METRES).toLong()
  private val columns = (ceil(bounds.maxX / STEP_METRES).toLong() - firstX).toInt() + 2
  private val rows = (ceil(bounds.maxY / STEP_METRES).toLong() - firstY).toInt() + 2

  /** The warped position minus the point's own, so it can be interpolated: x and y in turn. */
  private val offsets: DoubleArray = if (isPerPixel) DoubleArray(0) else DoubleArray(columns * rows * 2).also {
    for (row in 0 until rows) {
      for (column in 0 until columns) {
        val x = (firstX + column) * STEP_METRES
        val y = (firstY + row) * STEP_METRES
        val warped = CoverWarp.at(worldSeed, x, y)
        it[(row * columns + column) * 2] = warped[0] - x
        it[(row * columns + column) * 2 + 1] = warped[1] - y
      }
    }
  }

  /** Writes the warped position into [into], so a pass over a whole tile allocates nothing per pixel. */
  fun at(worldX: Double, worldY: Double, into: DoubleArray) {
    if (isPerPixel) {
      CoverWarp.at(worldSeed, worldX, worldY).copyInto(into)
      return
    }

    val column = floor(worldX / STEP_METRES).toLong()
    val row = floor(worldY / STEP_METRES).toLong()
    val tx = worldX / STEP_METRES - column
    val ty = worldY / STEP_METRES - row
    val low = ((row - firstY).toInt() * columns + (column - firstX).toInt()) * 2
    val high = low + columns * 2

    for (axis in 0..1) {
      val south = offsets[low + axis] + (offsets[low + 2 + axis] - offsets[low + axis]) * tx
      val north = offsets[high + axis] + (offsets[high + 2 + axis] - offsets[high + axis]) * tx
      into[axis] = (if (axis == 0) worldX else worldY) + south + (north - south) * ty
    }
  }

  private companion object {

    /** A quarter of the warp's shortest wave. */
    const val STEP_METRES = 50.0

    const val MAX_LATTICE_METRES_PER_PIXEL = 20.0
  }
}
