package net.bestia.worldgen.civ

/**
 * One rectangle of a building's footprint, in the prefab's own grid: metres from its south-west corner.
 *
 * A house with an L or a T for a plan is two or three of these side by side. Each is a rectangle on the grid,
 * so each can be walled and roofed with the same two metre pieces a plain house is.
 */
data class PrefabWing(val x: Int, val y: Int, val width: Int, val depth: Int) {

  fun covers(cellX: Int, cellY: Int): Boolean {
    return cellX in x until x + width && cellY in y until y + depth
  }

  fun overlaps(other: PrefabWing): Boolean {
    return x < other.x + other.width && other.x < x + width && y < other.y + other.depth && other.y < y + depth
  }

  /** Whether the two share a stretch of wall, so one can be walked into from the other. */
  fun adjoins(other: PrefabWing): Boolean {
    val alongX = minOf(x + width, other.x + other.width) - maxOf(x, other.x)
    val alongY = minOf(y + depth, other.y + other.depth) - maxOf(y, other.y)
    return (alongX == 0 && alongY > 0) || (alongY == 0 && alongX > 0)
  }
}
