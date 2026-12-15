package net.bestia.zone.breeding

import net.bestia.protocol.BestiaEggProto
import net.bestia.protocol.BestiaEggSmsgProto
import net.bestia.protocol.EnvelopeProto
import net.bestia.zone.message.SMSG

data class BestiaEggSMSG(
  val egg: BestiaEggProto.BestiaEgg,
) : SMSG {

  override fun toBnetEnvelope(): EnvelopeProto.Envelope {
    return EnvelopeProto.Envelope.newBuilder()
      .setBestiaEgg(BestiaEggSmsgProto.BestiaEggSMSG.newBuilder().setEgg(egg))
      .build()
  }
}
