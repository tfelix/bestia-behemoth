package net.bestia.zone.cards.match

import net.bestia.bnet.proto.CardMatchChallengeSmsgProto
import net.bestia.bnet.proto.EnvelopeProto
import net.bestia.zone.message.SMSG
import net.bestia.zone.util.EntityId

data class CardMatchChallengeSMSG(
  val matchId: Long,
  val challengerEntityId: EntityId,
  val challengerName: String,
  val challengerRating: Int,
) : SMSG {

  override fun toBnetEnvelope(): EnvelopeProto.Envelope {
    val challenge = CardMatchChallengeSmsgProto.CardMatchChallengeSMSG.newBuilder()
      .setMatchId(matchId)
      .setChallengerEntityId(challengerEntityId)
      .setChallengerName(challengerName)
      .setChallengerRating(challengerRating)

    return EnvelopeProto.Envelope.newBuilder()
      .setCardMatchChallenge(challenge)
      .build()
  }
}
