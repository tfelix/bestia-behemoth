package net.bestia.zone.cards.match

import net.bestia.protocol.CardMatchViewSmsgProto
import net.bestia.protocol.EnvelopeProto
import net.bestia.zone.message.SMSG

/** Built by [CardMatchWire.view]. */
data class CardMatchViewSMSG(val view: CardMatchViewSmsgProto.CardMatchViewSMSG) : SMSG {

  override fun toBnetEnvelope(): EnvelopeProto.Envelope {
    return EnvelopeProto.Envelope.newBuilder()
      .setCardMatchView(view)
      .build()
  }
}
