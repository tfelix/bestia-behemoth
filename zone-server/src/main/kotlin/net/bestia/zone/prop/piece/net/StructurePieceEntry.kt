package net.bestia.zone.prop.piece.net

import net.bestia.bnet.proto.ChunkStructuresSMSGProto
import net.bestia.zone.entity.StaticEntityKind

/** One standing piece as a client is told about it. [localX]/[localY] are inside the chunk, [z] is global. */
data class StructurePieceEntry(
  val pieceId: Long,
  val kind: StaticEntityKind,
  val localX: Int,
  val localY: Int,
  val z: Int,
  val turns: Int,
  val ownerMasterId: Long,
  val missingPermille: Int,
) {

  fun toProto(): ChunkStructuresSMSGProto.StructurePiece {
    return ChunkStructuresSMSGProto.StructurePiece.newBuilder()
      .setPieceId(pieceId)
      .setKind(kind.ordinal)
      .setLocalX(localX)
      .setLocalY(localY)
      .setZ(z)
      .setTurns(turns)
      .setOwnerMasterId(ownerMasterId)
      .setMissingPermille(missingPermille)
      .build()
  }
}
