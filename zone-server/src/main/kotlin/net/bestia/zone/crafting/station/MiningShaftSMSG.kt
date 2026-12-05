package net.bestia.zone.crafting.station

import net.bestia.bnet.proto.EnvelopeProto
import net.bestia.bnet.proto.MiningShaftSmsgProto
import net.bestia.zone.message.SMSG

/** A mining shaft's ore left in reach and its miner, for its owner's shaft window. */
data class MiningShaftSMSG(
  val structureId: Long,
  val opened: Boolean,

  /** Item id -> lumps of that ore left in reach. */
  val ore: Map<Long, Int>,

  /** The bestia that digs, or 0 when nobody does. */
  val workerEntityId: Long,
  val cannotMine: Boolean,
) : SMSG {

  override fun toBnetEnvelope(): EnvelopeProto.Envelope {
    val counts = ore.entries.sortedBy { it.key }.map { (itemId, count) ->
      MiningShaftSmsgProto.ShaftOreCount.newBuilder().setItemId(itemId.toInt()).setCount(count).build()
    }

    val message = MiningShaftSmsgProto.MiningShaftSMSG.newBuilder()
      .setStructureId(structureId)
      .setOpened(opened)
      .addAllOre(counts)
      .setWorkerEntityId(workerEntityId)
      .setCannotMine(cannotMine)
      .build()

    return EnvelopeProto.Envelope.newBuilder()
      .setMiningShaft(message)
      .build()
  }
}
