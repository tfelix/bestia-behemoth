package net.bestia.zone.cards.net

import net.bestia.protocol.EnvelopeProto.Envelope.MessageCase
import net.bestia.zone.cards.match.CardMatchService
import net.bestia.zone.message.IoMessageHandler
import net.bestia.zone.message.decoder
import org.springframework.stereotype.Component

@Component
class AnswerCardMatchHandler(private val matches: CardMatchService) : IoMessageHandler<AnswerCardMatchCMSG> {

  override val wire = decoder(MessageCase.ANSWER_CARD_MATCH) { accountId, envelope ->
    AnswerCardMatchCMSG.fromBnet(accountId, envelope.answerCardMatch)
  }

  override fun handle(msg: AnswerCardMatchCMSG): Boolean {
    matches.answer(msg.playerId, msg.matchId, msg.accept, msg.deckId)

    return true
  }
}
