package net.bestia.zone.structure.prefab

/** A spot inside a prefab, in its own grid. [z] is the floor of the storey it is on. */
data class PrefabAnchor(
  val kind: AnchorKind,
  val x: Int,
  val y: Int,
  val z: Int,
)
