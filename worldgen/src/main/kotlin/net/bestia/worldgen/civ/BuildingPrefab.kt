package net.bestia.worldgen.civ

/**
 * A town building as the layout needs to know it: the footprint a lot must hold, and where its door is.
 *
 * Only the outline. The walls, floors and roof it is built from are zone-server's `prefabs` folder, which this
 * module cannot read; the zone refuses to boot when a file disagrees with its row here.
 *
 * The prefab's own grid: x runs along the street front, y runs back from it, both in metres from the south-west
 * corner. The door is the gap at [doorX] in the front wall, at y = 0.
 */
data class BuildingPrefab(
  val id: Int,
  val name: String,
  val functions: Set<BuildingFunction>,
  val width: Int,
  val depth: Int,
  val storeys: Int,
  val doorX: Int,
) {

  init {
    require(width > 0 && width % PIECE_METRES == 0) { "$name is $width wide, not a whole number of pieces" }
    require(depth > 0 && depth % PIECE_METRES == 0) { "$name is $depth deep, not a whole number of pieces" }
    require(doorX in 0 until width && doorX % PIECE_METRES == 0) { "$name has its door at $doorX" }
    require(storeys >= 1) { "$name has $storeys storeys" }
  }

  private companion object {
    /** Every wall, floor and roof piece is two metres across. */
    const val PIECE_METRES = 2
  }
}
