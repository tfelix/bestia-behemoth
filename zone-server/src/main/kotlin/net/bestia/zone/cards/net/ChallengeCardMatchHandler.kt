package net.bestia.zone.cards.net

import net.bestia.bnet.proto.EnvelopeProto.Envelope.MessageCase
import net.bestia.zone.cards.match.CardMatchService
import net.bestia.zone.message.IoMessageHandler
import net.bestia.zone.message.decoder
import org.springframework.stereotype.Component

@Component
class ChallengeCardMatchHandler(private val matches: CardMatchService) : IoMessageHandler<ChallengeCardMatchCMSG> {

  override val wire = decoder(MessageCase.CHALLENGE_CARD_MATCH) { accountId, envelope ->
    ChallengeCardMatchCMSG.fromBnet(accountId, envelope.challengeCardMatch)
  }

  override fun handle(msg: ChallengeCardMatchCMSG): Boolean {
    matches.challenge(msg.playerId, msg.targetEntityId, msg.deckId)

    return true
  }
}
