package net.bestia.zone.cards.net

import net.bestia.bnet.proto.EnvelopeProto.Envelope.MessageCase
import net.bestia.zone.cards.CardDecks
import net.bestia.zone.message.IoMessageHandler
import net.bestia.zone.message.decoder
import org.springframework.stereotype.Component

@Component
class GetCardDecksHandler(private val decks: CardDecks) : IoMessageHandler<GetCardDecksCMSG> {

  override val wire = decoder(MessageCase.GET_CARD_DECKS) { accountId, _ ->
    GetCardDecksCMSG(accountId)
  }

  override fun handle(msg: GetCardDecksCMSG): Boolean {
    decks.send(msg.playerId)

    return true
  }
}
