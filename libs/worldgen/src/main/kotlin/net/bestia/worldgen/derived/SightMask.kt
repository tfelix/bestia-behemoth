package net.bestia.worldgen.derived

import net.bestia.worldgen.voxel.BlockType
import net.bestia.worldgen.voxel.Occupancy
import net.bestia.worldgen.voxel.VoxelChunk

/**
 * Which voxels of one chunk stop a line of sight, plus the structure walls on cell borders ([wallsAt]). Per voxel
 * rather than [OpacityGrid]'s four: at that size the ground under an entity's feet reads as a wall. A voxel blocks
 * from [OPAQUE_FROM] full, so a partly filled surface voxel does not.
 *
 * Every loaded chunk keeps one, so only the layers from [bandFrom] until [bandTo] have a bit per voxel. The solid
 * rock below them and the open air above them are one answer each.
 */
class SightMask private constructor(
  val size: Int,
  val height: Int,
  private val bandFrom: Int,
  private val bandTo: Int,
  private val isOpaqueBelow: Boolean,
  private val isOpaqueAbove: Boolean,
  private val bits: LongArray,
  private val structures: StructureCells?
) {

  /** Heap the voxels take, without the structures. */
  val voxelBytes: Int
    get() {
      return bits.size * Long.SIZE_BYTES
    }

  /** Whether the voxel at these local coordinates stops sight. Out of the chunk reads as clear. */
  fun blocks(localX: Int, localY: Int, localZ: Int): Boolean {
    if (localX < 0 || localY < 0 || localZ < 0 || localX >= size || localY >= size || localZ >= height) return false
    if (localZ < bandFrom) return isOpaqueBelow
    if (localZ >= bandTo) return isOpaqueAbove

    return isSet(bits, (localY * size + localX) * (bandTo - bandFrom) + localZ - bandFrom)
  }

  /** The [Edges] walls of a built cell, [Edges.NONE] where nothing is built. */
  fun wallsAt(localX: Int, localY: Int, localZ: Int): Int {
    val cells = structures ?: return Edges.NONE
    if (!cells.hasColumn(localX, localY)) return Edges.NONE

    return cells.edgesAt(localX, localY, localZ)
  }

  companion object {

    /** Fill from which a voxel or a built cell counts as opaque. */
    const val OPAQUE_FROM = Occupancy.FULL / 2

    fun of(voxels: VoxelChunk, structures: StructureCells? = null): SightMask {
      val bits = LongArray((voxels.volume + 63) / 64)

      for (index in 0 until voxels.volume) {
        val block = BlockType.ofOrNull(voxels.blocks[index].toInt() and 0xFF) ?: continue
        if (!block.solid) continue
        if (Occupancy.unsigned(voxels.occupancy[index]) < OPAQUE_FROM) continue

        set(bits, index)
      }

      if (structures != null && structures.cellCount > 0) {
        for (localY in 0 until voxels.size) {
          for (localX in 0 until voxels.size) {
            if (!structures.hasColumn(localX, localY)) continue
            val offset = voxels.columnOffset(localX, localY)
            for (localZ in 0 until voxels.height) {
              if (structures.fillAt(localX, localY, localZ) < OPAQUE_FROM) continue
              set(bits, offset + localZ)
            }
          }
        }
      }

      return bandOf(voxels.size, voxels.height, bits, structures)
    }

    /** Keeps what lies between the lowest and the highest layer that is neither all opaque nor all clear. */
    private fun bandOf(size: Int, height: Int, whole: LongArray, structures: StructureCells?): SightMask {
      val columns = size * size
      val opaqueInLayer = IntArray(height)
      for (column in 0 until columns) {
        val offset = column * height
        for (layer in 0 until height) if (isSet(whole, offset + layer)) opaqueInLayer[layer]++
      }

      val lowest = opaqueInLayer.first()
      val highest = opaqueInLayer.last()
      var from = 0
      var to = height
      if (lowest == 0 || lowest == columns) while (from < to && opaqueInLayer[from] == lowest) from++
      if (highest == 0 || highest == columns) while (to > from && opaqueInLayer[to - 1] == highest) to--

      val bandHeight = to - from
      val band = LongArray((columns * bandHeight + 63) / 64)
      for (column in 0 until columns) {
        for (layer in 0 until bandHeight) {
          if (isSet(whole, column * height + from + layer)) set(band, column * bandHeight + layer)
        }
      }

      return SightMask(size, height, from, to, lowest == columns, highest == columns, band, structures)
    }

    private fun isSet(bits: LongArray, index: Int): Boolean {
      return bits[index ushr 6] and (1L shl index) != 0L
    }

    private fun set(bits: LongArray, index: Int) {
      bits[index ushr 6] = bits[index ushr 6] or (1L shl index)
    }
  }
}
