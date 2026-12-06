package net.bestia.zone.structure.prefab

/**
 * A spot inside a prefab, in its own grid. [z] is the floor of the storey it is on. [facing] counts quarter turns
 * like a piece's `turns`: 0 faces +x, 1 faces -y (out of the front door), 2 faces -x, 3 faces +y.
 */
data class PrefabAnchor(
  val kind: AnchorKind,
  val x: Int,
  val y: Int,
  val z: Int,
  val facing: Int = 0,
)
