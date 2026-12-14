package net.bestia.zone.cards.net

import net.bestia.bnet.proto.DeleteCardDeckCmsgProto
import net.bestia.zone.message.CMSG

data class DeleteCardDeckCMSG(
  override val playerId: Long,
  val deckId: Long,
) : CMSG {
  companion object {
    fun fromBnet(accountId: Long, proto: DeleteCardDeckCmsgProto.DeleteCardDeckCMSG): DeleteCardDeckCMSG {
      return DeleteCardDeckCMSG(accountId, proto.deckId)
    }
  }
}
