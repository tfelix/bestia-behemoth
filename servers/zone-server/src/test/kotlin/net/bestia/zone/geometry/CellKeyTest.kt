package net.bestia.zone.geometry

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class CellKeyTest {

  @Test
  fun `a block of neighbouring cells spreads over the buckets of a hash map`() {
    val aroundTheOrigin = blockAt(-BLOCK_EDGE / 2, -BLOCK_EDGE / 2)
    val farOut = blockAt(4_000, -3_000)

    for (block in listOf(aroundTheOrigin, farOut)) {
      val fullest = cellsPerBucket(block).max()

      assertTrue(fullest < TREEIFY_THRESHOLD, "$fullest of ${block.size} cells share one bucket")
    }
  }

  @Test
  fun `the same cell is the same key`() {
    assertEquals(CellKey(-3, 7), CellKey(-3L, 7L))
    assertEquals(CellKey(-3, 7).hashCode(), CellKey(-3L, 7L).hashCode())
  }

  @Test
  fun `the packed form holds x above y, negative ones too`() {
    for (x in listOf(Int.MIN_VALUE, -70_000, -1, 0, 1, 70_000, Int.MAX_VALUE)) {
      for (y in listOf(Int.MIN_VALUE, -70_000, -1, 0, 1, 70_000, Int.MAX_VALUE)) {
        val packed = CellKey(x, y).packed

        assertEquals(x, (packed shr 32).toInt(), "x of ($x, $y)")
        assertEquals(y, packed.toInt(), "y of ($x, $y)")
      }
    }
  }

  private fun blockAt(firstX: Int, firstY: Int): List<CellKey> {
    return (0 until BLOCK_EDGE).flatMap { dx -> (0 until BLOCK_EDGE).map { dy -> CellKey(firstX + dx, firstY + dy) } }
  }

  /** How [HashMap] spreads these keys: it folds the high half of the hash into the low one and masks the rest. */
  private fun cellsPerBucket(keys: List<Any>): IntArray {
    val cells = IntArray(tableSizeFor(keys.size))
    for (key in keys) {
      val hash = key.hashCode()
      cells[(hash xor (hash ushr 16)) and (cells.size - 1)]++
    }
    return cells
  }

  /** The table of a [HashMap] with the default load factor of 0.75. */
  private fun tableSizeFor(entries: Int): Int {
    return Integer.highestOneBit((entries / 0.75).toInt()) * 2
  }

  private companion object {
    const val BLOCK_EDGE = 256

    /** `HashMap.TREEIFY_THRESHOLD`: a bucket with this many entries becomes a tree. */
    const val TREEIFY_THRESHOLD = 8
  }
}
