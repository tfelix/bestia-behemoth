package net.bestia.zone.atonement

import net.bestia.bnet.proto.AtonementOfferSmsgProto
import net.bestia.bnet.proto.EnvelopeProto
import net.bestia.zone.message.SMSG
import net.bestia.zone.util.EntityId
import net.bestia.zone.util.PlayerBestiaId

/** What atoning at the shrine [shrineEntityId] costs, and which of the master's bestias may be given up. */
data class AtonementOfferSMSG(
  val shrineEntityId: EntityId,
  val coins: Long,
  val bestiaLevel: Int,
  val bestias: List<Bestia>,
) : SMSG {

  data class Bestia(
    val playerBestiaId: PlayerBestiaId,
    val mobId: Long,
    val name: String,
    val level: Int,
    val stored: Boolean,
  )

  override fun toBnetEnvelope(): EnvelopeProto.Envelope {
    val offer = AtonementOfferSmsgProto.AtonementOfferSMSG.newBuilder()
      .setShrineEntityId(shrineEntityId)
      .setCoins(coins)
      .setBestiaLevel(bestiaLevel)

    for (bestia in bestias) {
      offer.addBestias(
        AtonementOfferSmsgProto.AtonementOfferSMSG.Bestia.newBuilder()
          .setPlayerBestiaId(bestia.playerBestiaId)
          .setMobId(bestia.mobId.toInt())
          .setName(bestia.name)
          .setLevel(bestia.level)
          .setStored(bestia.stored)
      )
    }

    return EnvelopeProto.Envelope.newBuilder()
      .setAtonementOffer(offer)
      .build()
  }
}
