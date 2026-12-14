package net.bestia.zone.cards.net

import net.bestia.bnet.proto.SaveCardDeckCmsgProto
import net.bestia.zone.message.CMSG

data class SaveCardDeckCMSG(
  override val playerId: Long,
  /** Null makes a new deck. */
  val deckId: Long?,
  val name: String,
  /** Copies by rules card id. */
  val cards: Map<Int, Int>,
) : CMSG {
  companion object {
    fun fromBnet(accountId: Long, proto: SaveCardDeckCmsgProto.SaveCardDeckCMSG): SaveCardDeckCMSG {
      val cards = proto.cardsList.groupBy({ it.cardRulesId }, { it.copies }).mapValues { (_, copies) -> copies.sum() }
      return SaveCardDeckCMSG(accountId, proto.deckId.takeIf { it != 0L }, proto.name, cards)
    }
  }
}
