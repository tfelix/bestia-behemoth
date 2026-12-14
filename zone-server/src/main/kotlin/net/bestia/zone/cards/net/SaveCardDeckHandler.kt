package net.bestia.zone.cards.net

import net.bestia.bnet.proto.EnvelopeProto.Envelope.MessageCase
import net.bestia.zone.cards.CardDecks
import net.bestia.zone.message.IoMessageHandler
import net.bestia.zone.message.decoder
import org.springframework.stereotype.Component

@Component
class SaveCardDeckHandler(private val decks: CardDecks) : IoMessageHandler<SaveCardDeckCMSG> {

  override val wire = decoder(MessageCase.SAVE_CARD_DECK) { accountId, envelope ->
    SaveCardDeckCMSG.fromBnet(accountId, envelope.saveCardDeck)
  }

  override fun handle(msg: SaveCardDeckCMSG): Boolean {
    decks.save(msg.playerId, msg.deckId, msg.name, msg.cards)

    return true
  }
}
