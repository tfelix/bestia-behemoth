package net.bestia.zone.postal.office

import net.bestia.protocol.EnvelopeProto
import net.bestia.protocol.ParcelSentSmsgProto
import net.bestia.zone.message.SMSG
import net.bestia.zone.postal.parcel.ParcelService

data class ParcelSentSMSG(
  val quote: ParcelService.Quote,
) : SMSG {

  override fun toBnetEnvelope(): EnvelopeProto.Envelope {
    return EnvelopeProto.Envelope.newBuilder()
      .setParcelSent(
        ParcelSentSmsgProto.ParcelSentSMSG.newBuilder()
          .setRecipientName(quote.recipientName)
          .setDestinationName(quote.destinationName)
          .setLatestArrivalEpochSeconds(quote.latestArrival.epochSecond)
      )
      .build()
  }
}
