package net.bestia.zone.structure

import net.bestia.worldgen.derived.Edges

/** One cell a placed piece fills, at a global voxel position. Fill, edges and frames as in [StructurePiece.Cell]. */
data class StructureCell(
  val x: Long,
  val y: Long,
  val z: Long,
  val fill: Int,
  val edges: Int,
  val frames: Int = Edges.NONE
)
