package net.bestia.worldgen.civ

import net.bestia.worldgen.vector.Vec2d
import kotlin.math.abs

/**
 * A prefab set down in the world: which one, turned how far, and where its south-west cell went.
 *
 * Turns follow the building pieces' own rule, one turn taking x+ to y-, so the zone builds the pieces with the
 * same arithmetic it rasterises a player's wall with. [originX]/[originY] is the world cell the prefab's cell
 * (0, 0) lands in, in whole metres, so every piece sits on the voxel grid.
 */
internal data class PlacedPrefab(
  val prefab: BuildingPrefab,
  val turns: Int,
  val originX: Long,
  val originY: Long,
) {

  /** The middle of the footprint, in world metres. */
  val centre: Vec2d
    get() {
      val offset = turned(prefab.width / 2.0 - HALF_CELL, prefab.depth / 2.0 - HALF_CELL, turns)
      return Vec2d(originX + offset.x + HALF_CELL, originY + offset.y + HALF_CELL)
    }

  /** Back from the street: where the prefab's own y axis points in the world. The door faces the other way. */
  val inwards: Vec2d
    get() {
      return turned(0.0, 1.0, turns)
    }

  /** Along the street front: where the prefab's own x axis points. */
  val along: Vec2d
    get() {
      return turned(1.0, 0.0, turns)
    }

  companion object {
    private const val HALF_CELL = 0.5

    /**
     * [prefab] turned to the world axis nearest [inwards] and centred as near [centre] as whole metres allow.
     *
     * @param inwards the direction back from the street
     */
    fun near(prefab: BuildingPrefab, centre: Vec2d, inwards: Vec2d): PlacedPrefab {
      val turns = (0..3).maxBy { turned(0.0, 1.0, it) dot inwards }
      val offset = turned(prefab.width / 2.0 - HALF_CELL, prefab.depth / 2.0 - HALF_CELL, turns)
      val originX = Math.round(centre.x - offset.x - HALF_CELL)
      val originY = Math.round(centre.y - offset.y - HALF_CELL)

      return PlacedPrefab(prefab, turns, originX, originY)
    }

    /**
     * Whether [prefab], turned to the world axis nearest [inwards], fits a box of these half extents laid along the
     * street and back from it.
     *
     * The half metre [near] may shift it to reach whole metres is not counted: it lands in the gap plots leave
     * between them. Counting it emptied every hamlet, whose plots are cut to the smallest building allowed.
     */
    fun fits(prefab: BuildingPrefab, inwards: Vec2d, halfFrontage: Double, halfDepth: Double): Boolean {
      val axis = turned(0.0, 1.0, (0..3).maxBy { turned(0.0, 1.0, it) dot inwards })
      val c = abs(axis dot inwards)
      val s = abs(axis cross inwards)
      val halfWidth = prefab.width / 2.0
      val halfDeep = prefab.depth / 2.0

      return halfWidth * c + halfDeep * s <= halfFrontage && halfWidth * s + halfDeep * c <= halfDepth
    }

    /** Half of what [prefab], turned to the world axis nearest [inwards], takes of a plot's depth. */
    fun halfDepthAlong(prefab: BuildingPrefab, inwards: Vec2d): Double {
      val axis = turned(0.0, 1.0, (0..3).maxBy { turned(0.0, 1.0, it) dot inwards })

      return prefab.width / 2.0 * abs(axis cross inwards) + prefab.depth / 2.0 * abs(axis dot inwards)
    }

    /** The pieces' rotation: one turn takes x+ to y-. */
    fun turned(x: Double, y: Double, turns: Int): Vec2d {
      return when (Math.floorMod(turns, 4)) {
        0 -> Vec2d(x, y)
        1 -> Vec2d(y, -x)
        2 -> Vec2d(-x, -y)
        else -> Vec2d(-y, x)
      }
    }
  }
}
