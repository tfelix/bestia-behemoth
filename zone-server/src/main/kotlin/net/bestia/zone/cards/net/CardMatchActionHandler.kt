package net.bestia.zone.cards.net

import net.bestia.bnet.proto.EnvelopeProto.Envelope.MessageCase
import net.bestia.zone.cards.match.CardMatchService
import net.bestia.zone.message.IoMessageHandler
import net.bestia.zone.message.decoder
import org.springframework.stereotype.Component

@Component
class CardMatchActionHandler(private val matches: CardMatchService) : IoMessageHandler<CardMatchActionCMSG> {

  override val wire = decoder(MessageCase.CARD_MATCH_ACTION) { accountId, envelope ->
    CardMatchActionCMSG.fromBnet(accountId, envelope.cardMatchAction)
  }

  override fun handle(msg: CardMatchActionCMSG): Boolean {
    matches.act(msg.playerId, msg.matchId, msg.action)

    return true
  }
}
