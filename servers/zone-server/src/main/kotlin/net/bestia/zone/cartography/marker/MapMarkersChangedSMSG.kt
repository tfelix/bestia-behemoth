package net.bestia.zone.cartography.marker

import net.bestia.protocol.EnvelopeProto
import net.bestia.protocol.MapMarkersChangedSMSGProto
import net.bestia.zone.message.SMSG

data class MapMarkersChangedSMSG(
  val revision: Long,
) : SMSG {

  override fun toBnetEnvelope(): EnvelopeProto.Envelope {
    return EnvelopeProto.Envelope.newBuilder()
      .setMapMarkersChanged(MapMarkersChangedSMSGProto.MapMarkersChangedSMSG.newBuilder().setRevision(revision))
      .build()
  }
}
