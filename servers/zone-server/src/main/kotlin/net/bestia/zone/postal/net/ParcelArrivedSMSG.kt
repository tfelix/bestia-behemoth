package net.bestia.zone.postal.net

import net.bestia.protocol.EnvelopeProto
import net.bestia.protocol.ParcelArrivedSmsgProto
import net.bestia.zone.message.SMSG

data class ParcelArrivedSMSG(
  val senderName: String,
  val officeName: String,
) : SMSG {

  override fun toBnetEnvelope(): EnvelopeProto.Envelope {
    return EnvelopeProto.Envelope.newBuilder()
      .setParcelArrived(
        ParcelArrivedSmsgProto.ParcelArrivedSMSG.newBuilder().setSenderName(senderName).setOfficeName(officeName)
      )
      .build()
  }
}
