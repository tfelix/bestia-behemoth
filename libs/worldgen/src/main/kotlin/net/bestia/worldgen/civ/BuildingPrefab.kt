package net.bestia.worldgen.civ

/**
 * A town building as the layout needs to know it: the footprint a lot must hold, and where its door is.
 *
 * Only the outline. The walls, floors and roof it is built from are zone-server's `prefabs` folder, which this
 * module cannot read; the zone refuses to boot when a file disagrees with its row here.
 *
 * The prefab's own grid: x runs along the street front, y runs back from it, both in metres from the south-west
 * corner. The door is the gap at [doorX] in the front wall, at y = 0.
 *
 * [width] by [depth] is the box a lot must hold. A house with an L or a T for a plan fills only part of it:
 * its [wings]. The layout still places the box, so the corner a wing leaves free is the house's own yard.
 */
data class BuildingPrefab(
  val id: Int,
  val name: String,
  val functions: Set<BuildingFunction>,
  val width: Int,
  val depth: Int,
  val storeys: Int,
  val doorX: Int,
  /** The rectangles the building stands on. Empty for a plain house, which is the whole box. */
  val wings: List<PrefabWing> = emptyList(),
) {

  /** The building's footprint as rectangles: its [wings], or the whole box. */
  val parts: List<PrefabWing>
    get() {
      return wings.ifEmpty { listOf(PrefabWing(0, 0, width, depth)) }
    }

  /** Square metres under its roof. Less than the box for an L or a T. */
  val floorArea: Int
    get() {
      return parts.sumOf { it.width * it.depth }
    }

  fun covers(cellX: Int, cellY: Int): Boolean {
    return parts.any { it.covers(cellX, cellY) }
  }

  init {
    require(width > 0 && width % PIECE_METRES == 0) { "$name is $width wide, not a whole number of pieces" }
    require(depth > 0 && depth % PIECE_METRES == 0) { "$name is $depth deep, not a whole number of pieces" }
    require(doorX in 0 until width && doorX % PIECE_METRES == 0) { "$name has its door at $doorX" }
    require(storeys >= 1) { "$name has $storeys storeys" }

    for (wing in wings) {
      require(listOf(wing.x, wing.y, wing.width, wing.depth).all { it % PIECE_METRES == 0 } && wing.width > 0 && wing.depth > 0) {
        "$name has the wing $wing, not on whole pieces"
      }
      require(wing.x >= 0 && wing.y >= 0 && wing.x + wing.width <= width && wing.y + wing.depth <= depth) {
        "$name has the wing $wing outside its $width by $depth box"
      }
      require(wings.none { it !== wing && it.overlaps(wing) }) { "$name has two wings on the same ground" }
      require(wings.size == 1 || wings.any { it !== wing && it.adjoins(wing) }) { "$name has the wing $wing standing apart" }
    }
    require(covers(doorX, 0)) { "$name has its door at $doorX, where it has no front wall" }
    require(parts.maxOf { it.x + it.width } == width && parts.maxOf { it.y + it.depth } == depth) {
      "$name does not reach the edges of its $width by $depth box"
    }
  }

  private companion object {
    /** Every wall, floor and roof piece is two metres across. */
    const val PIECE_METRES = 2
  }
}
