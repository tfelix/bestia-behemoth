package net.bestia.zone.structure.prefab

import net.bestia.zone.geometry.Vec3L
import net.bestia.zone.structure.StructureCell
import net.bestia.zone.structure.StructurePieceCatalogue
import net.bestia.zone.structure.StructureRasterizer
import kotlin.math.PI

/**
 * Where a prefab's pieces land once its building is set down: turned by the building's quarter turns about its
 * origin cell, the turn worldgen's `PlacedPrefab` uses. A piece turned inside the prefab turns on top of that.
 */
object PrefabPlacement {

  /** Every cell of [layout] set down with its cell (0, 0, 0) at [origin] and turned [turns] quarter turns. */
  fun cellsOf(
    layout: BuildingPrefabLayout,
    pieces: StructurePieceCatalogue,
    origin: Vec3L,
    turns: Int,
  ): List<StructureCell> {
    return layout.pieces.flatMap { piece ->
      val at = pointOf(origin, piece.x, piece.y, piece.z, turns)
      StructureRasterizer.rasterize(pieces.of(piece.kind), at, piece.turns + turns)
    }
  }

  /** Where the prefab's own cell ([x], [y], [z]) lands. */
  fun pointOf(origin: Vec3L, x: Int, y: Int, z: Int, turns: Int): Vec3L {
    val (dx, dy) = when (Math.floorMod(turns, 4)) {
      0 -> x.toLong() to y.toLong()
      1 -> y.toLong() to -x.toLong()
      2 -> -x.toLong() to -y.toLong()
      else -> -y.toLong() to x.toLong()
    }

    return Vec3L(origin.x + dx, origin.y + dy, origin.z + z)
  }

  /** A piece's turn as a yaw: a quarter turn takes the model's front from +x to -y, as the client draws pieces. */
  fun yawOf(quarterTurns: Int): Float {
    return (Math.floorMod(quarterTurns, 4) * PI / 2).toFloat()
  }
}
