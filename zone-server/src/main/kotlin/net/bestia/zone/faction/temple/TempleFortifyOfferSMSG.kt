package net.bestia.zone.faction.temple

import net.bestia.bnet.proto.EnvelopeProto
import net.bestia.bnet.proto.TempleFortifyOfferSmsgProto
import net.bestia.zone.message.SMSG

/** Asks a member whether to pay the next step of its temple's fortification. [coins] is 0 at the top. */
data class TempleFortifyOfferSMSG(
  val templeEntityId: Long,
  val level: Int,
  val steps: Int,
  val coins: Long,
) : SMSG {

  override fun toBnetEnvelope(): EnvelopeProto.Envelope {
    val offer = TempleFortifyOfferSmsgProto.TempleFortifyOfferSMSG.newBuilder()
      .setTempleEntityId(templeEntityId)
      .setLevel(level)
      .setSteps(steps)
      .setCoins(coins)
      .build()

    return EnvelopeProto.Envelope.newBuilder()
      .setTempleFortifyOffer(offer)
      .build()
  }
}
