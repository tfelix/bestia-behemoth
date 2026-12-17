package net.bestia.worldgen.civ

import net.bestia.worldgen.vector.FootprintFeature
import net.bestia.worldgen.vector.Vec2d

/**
 * One wing of a building as it stands in the world: a rectangle with its long axis.
 *
 * A building feature is the box its lot holds. What stands in the box is read back from the prefab it names,
 * so a plan and a client draw the L of an L-shaped house and not the square round it.
 */
class PlacedWing(val centre: Vec2d, val bearing: Vec2d, val halfLength: Double, val halfWidth: Double) {

  /** The four corners, counter-clockwise from `(-length, -width)`, as `FootprintFeature.corners` gives them. */
  fun corners(): List<Vec2d> {
    val along = bearing * halfLength
    val across = bearing.perpendicular() * halfWidth
    return listOf(centre - along - across, centre + along - across, centre + along + across, centre - along + across)
  }

  companion object {

    /** The wings of [building]: those of its prefab, or the one rectangle of a building that has none. */
    fun of(building: FootprintFeature): List<PlacedWing> {
      val whole = listOf(PlacedWing(building.center, building.bearing, building.halfLength, building.halfWidth))
      val table = building.attributes ?: return whole
      if (BuildingChannels.PREFAB !in table.channelNames) return whole

      val prefab = BuildingPrefabs.ALL.firstOrNull { it.id == building.attribute(BuildingChannels.PREFAB).toInt() }
      if (prefab == null || prefab.wings.isEmpty()) return whole

      val turns = building.attribute(BuildingChannels.PREFAB_TURNS).toInt()
      val origin = Vec2d(
        building.attribute(BuildingChannels.PREFAB_ORIGIN_X) + HALF_CELL,
        building.attribute(BuildingChannels.PREFAB_ORIGIN_Y) + HALF_CELL
      )

      return prefab.wings.map { wing ->
        val middle = PlacedPrefab.turned(wing.x + wing.width / 2.0 - HALF_CELL, wing.y + wing.depth / 2.0 - HALF_CELL, turns)
        val alongIsLong = wing.width >= wing.depth
        PlacedWing(
          centre = origin + middle,
          bearing = if (alongIsLong) PlacedPrefab.turned(1.0, 0.0, turns) else PlacedPrefab.turned(0.0, 1.0, turns),
          halfLength = maxOf(wing.width, wing.depth) / 2.0,
          halfWidth = minOf(wing.width, wing.depth) / 2.0
        )
      }
    }

    private const val HALF_CELL = 0.5
  }
}
