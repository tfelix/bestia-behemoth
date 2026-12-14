package net.bestia.zone.cards.net

import net.bestia.bnet.proto.AnswerCardMatchCmsgProto
import net.bestia.zone.message.CMSG

data class AnswerCardMatchCMSG(
  override val playerId: Long,
  val matchId: Long,
  val accept: Boolean,
  /** Ignored when declining. */
  val deckId: Long,
) : CMSG {
  companion object {
    fun fromBnet(accountId: Long, proto: AnswerCardMatchCmsgProto.AnswerCardMatchCMSG): AnswerCardMatchCMSG {
      return AnswerCardMatchCMSG(accountId, proto.matchId, proto.accept, proto.deckId)
    }
  }
}
