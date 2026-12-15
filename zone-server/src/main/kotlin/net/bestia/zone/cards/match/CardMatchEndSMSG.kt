package net.bestia.zone.cards.match

import net.bestia.bnet.proto.CardMatchEndSmsgProto
import net.bestia.bnet.proto.EnvelopeProto
import net.bestia.zone.message.SMSG

data class CardMatchEndSMSG(
  val matchId: Long,
  val result: Result,
  val reason: Reason,
  /** The master's rating and record after the match. */
  val standing: CardRatings.Change,
) : SMSG {

  enum class Result { WON, LOST, DRAW, ABORTED }

  enum class Reason { PLAYED_OUT, CONCEDED, TIMEOUT, DISCONNECTED, WALKED_AWAY, ATTACKED, CARDS_NOT_OWNED }

  override fun toBnetEnvelope(): EnvelopeProto.Envelope {
    val end = CardMatchEndSmsgProto.CardMatchEndSMSG.newBuilder()
      .setMatchId(matchId)
      .setResult(CardMatchEndSmsgProto.CardMatchEndSMSG.Result.valueOf("RESULT_${result.name}"))
      .setReason(CardMatchEndSmsgProto.CardMatchEndSMSG.Reason.valueOf("REASON_${reason.name}"))
      .setRatingBefore(standing.before)
      .setRatingAfter(standing.after)
      .setWins(standing.wins)
      .setLosses(standing.losses)
      .setDraws(standing.draws)

    return EnvelopeProto.Envelope.newBuilder()
      .setCardMatchEnd(end)
      .build()
  }
}
