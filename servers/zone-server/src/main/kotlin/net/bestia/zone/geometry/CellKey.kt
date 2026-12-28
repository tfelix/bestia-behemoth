package net.bestia.zone.geometry

import net.bestia.zone.util.mixedHash

/**
 * One cell of a 2D grid, as the key of a hash map or set.
 *
 * A packed `Long` is a poor key: its hash is `x xor y`, so a block of neighbouring cells shares a few buckets.
 */
data class CellKey(val x: Int, val y: Int) {

  constructor(x: Long, y: Long) : this(x.toInt(), y.toInt())

  val packed: Long
    get() {
      return (x.toLong() shl 32) or (y.toLong() and 0xFFFFFFFFL)
    }

  override fun hashCode(): Int {
    return mixedHash(packed)
  }
}
