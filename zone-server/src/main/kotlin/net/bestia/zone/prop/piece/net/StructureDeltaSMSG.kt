package net.bestia.zone.prop.piece.net

import net.bestia.bnet.proto.ChunkStructuresSMSGProto
import net.bestia.bnet.proto.EnvelopeProto
import net.bestia.worldgen.core.ChunkPos
import net.bestia.zone.message.SMSG
import net.bestia.zone.world.stream.ChunkCoords

/** One tick's changes to the pieces of one chunk column. */
data class StructureDeltaSMSG(
  val chunk: ChunkPos,
  val added: List<StructurePieceEntry>,
  val removed: List<Long>,
  val damaged: List<Damage>,
) : SMSG {

  /** @property dealt health taken off this tick, for the number a client floats over the piece */
  data class Damage(val pieceId: Long, val missingPermille: Int, val dealt: Int)

  override fun toBnetEnvelope(): EnvelopeProto.Envelope {
    val message = ChunkStructuresSMSGProto.StructureDeltaSMSG.newBuilder()
      .setPos(ChunkCoords.toProto(chunk))
    added.forEach { message.addAdded(it.toProto()) }
    removed.forEach { message.addRemoved(it) }
    damaged.forEach {
      message.addDamaged(
        ChunkStructuresSMSGProto.StructureDeltaSMSG.Damage.newBuilder()
          .setPieceId(it.pieceId)
          .setMissingPermille(it.missingPermille)
          .setDealt(it.dealt)
          .build()
      )
    }

    return EnvelopeProto.Envelope.newBuilder()
      .setStructureDelta(message.build())
      .build()
  }
}
