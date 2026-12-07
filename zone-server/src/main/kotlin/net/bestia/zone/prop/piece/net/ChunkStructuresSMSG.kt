package net.bestia.zone.prop.piece.net

import net.bestia.bnet.proto.ChunkStructuresSMSGProto
import net.bestia.bnet.proto.EnvelopeProto
import net.bestia.worldgen.core.ChunkPos
import net.bestia.zone.message.SMSG
import net.bestia.zone.world.stream.ChunkCoords

/**
 * Every standing piece whose origin is in one chunk column, and every standing prefab building whose centre is;
 * replaces what the client held for that column.
 */
data class ChunkStructuresSMSG(
  val chunk: ChunkPos,
  val pieces: List<StructurePieceEntry>,
  val prefabs: List<StructurePrefabEntry> = emptyList(),
) : SMSG {

  override fun toBnetEnvelope(): EnvelopeProto.Envelope {
    val message = ChunkStructuresSMSGProto.ChunkStructuresSMSG.newBuilder()
      .setPos(ChunkCoords.toProto(chunk))
    pieces.forEach { message.addPieces(it.toProto()) }
    prefabs.forEach { message.addPrefabs(it.toProto()) }

    return EnvelopeProto.Envelope.newBuilder()
      .setChunkStructures(message.build())
      .build()
  }

  override fun toString(): String {
    return "ChunkStructuresSMSG($chunk, ${pieces.size} pieces, ${prefabs.size} prefabs)"
  }
}
