package net.bestia.zone.cards.net

import net.bestia.bnet.proto.CardActionProto.CardAction
import net.bestia.bnet.proto.CardMatchActionCmsgProto
import net.bestia.zone.message.CMSG

/** Keeps the typed action: [net.bestia.zone.cards.match.CardMatchWire] reads it for the engine. */
data class CardMatchActionCMSG(
  override val playerId: Long,
  val matchId: Long,
  val action: CardAction,
) : CMSG {
  companion object {
    fun fromBnet(accountId: Long, proto: CardMatchActionCmsgProto.CardMatchActionCMSG): CardMatchActionCMSG {
      return CardMatchActionCMSG(accountId, proto.matchId, proto.action)
    }
  }
}
