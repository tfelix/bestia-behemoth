package net.bestia.zone.cards.net

import net.bestia.bnet.proto.EnvelopeProto.Envelope.MessageCase
import net.bestia.zone.cards.CardDecks
import net.bestia.zone.message.IoMessageHandler
import net.bestia.zone.message.decoder
import org.springframework.stereotype.Component

@Component
class DeleteCardDeckHandler(private val decks: CardDecks) : IoMessageHandler<DeleteCardDeckCMSG> {

  override val wire = decoder(MessageCase.DELETE_CARD_DECK) { accountId, envelope ->
    DeleteCardDeckCMSG.fromBnet(accountId, envelope.deleteCardDeck)
  }

  override fun handle(msg: DeleteCardDeckCMSG): Boolean {
    decks.delete(msg.playerId, msg.deckId)

    return true
  }
}
