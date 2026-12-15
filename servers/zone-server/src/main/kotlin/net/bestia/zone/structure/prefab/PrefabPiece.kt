package net.bestia.zone.structure.prefab

import net.bestia.zone.entity.StaticEntityKind

/** One piece of a prefab in the prefab's own grid, before its building is placed or turned. */
data class PrefabPiece(
  val kind: StaticEntityKind,
  val x: Int,
  val y: Int,
  val z: Int,
  val turns: Int,
)
