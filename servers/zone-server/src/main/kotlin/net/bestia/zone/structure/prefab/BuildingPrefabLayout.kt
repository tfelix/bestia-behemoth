package net.bestia.zone.structure.prefab

import net.bestia.worldgen.civ.BuildingPrefab
import net.bestia.worldgen.civ.RoofShape

/** A prefab in full: worldgen's outline, the pieces it is built from and the spots inside it. */
data class BuildingPrefabLayout(
  val prefab: BuildingPrefab,
  val roof: RoofShape,
  val pieces: List<PrefabPiece>,
  val anchors: List<PrefabAnchor>,
)
