package net.bestia.zone.prop.piece.net

import net.bestia.bnet.proto.ChunkStructuresSMSGProto

/** A prefab building as a client is told about it; it expands the pieces itself. Positions are global voxels. */
data class StructurePrefabEntry(
  val prefabId: Int,
  val turns: Int,
  val originX: Int,
  val originY: Int,
  val floorZ: Int,
) {

  fun toProto(): ChunkStructuresSMSGProto.PrefabInstance {
    return ChunkStructuresSMSGProto.PrefabInstance.newBuilder()
      .setPrefabId(prefabId)
      .setTurns(turns)
      .setOriginX(originX)
      .setOriginY(originY)
      .setFloorZ(floorZ)
      .build()
  }
}
