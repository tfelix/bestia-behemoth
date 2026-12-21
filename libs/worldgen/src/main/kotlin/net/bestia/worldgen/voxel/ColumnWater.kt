package net.bestia.worldgen.voxel

/**
 * The water surface over a column, by the rule [ChunkMaterializer] fills water with.
 *
 * Its own object so that whatever has to agree with the chunks without building one - the map - reads the same
 * rule rather than a copy of it.
 */
object ColumnWater {

  /**
   * The highest of three surfaces: [standing] (sea, or a lake the priority-flood found; never NaN), [flowing] (a
   * river channel) and [impounded] (a pond). The last two are NaN where nothing covers the column.
   *
   * Taking the highest is what makes the combinations come out right without a single special case. A river
   * running into a lake takes the lake's level, because by the time the channel reaches it the lake surface is
   * the higher of the two. A pond the river feeds behaves the same way, from the other side.
   */
  fun highest(standing: Double, flowing: Double, impounded: Double): Double {
    var water = standing
    if (!flowing.isNaN() && flowing > water) water = flowing
    if (!impounded.isNaN() && impounded > water) water = impounded
    return water
  }
}
