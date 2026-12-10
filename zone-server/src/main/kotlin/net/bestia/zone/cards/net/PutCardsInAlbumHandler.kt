package net.bestia.zone.cards.net

import net.bestia.bnet.proto.EnvelopeProto.Envelope.MessageCase
import net.bestia.zone.cards.CardAlbums
import net.bestia.zone.message.IoMessageHandler
import net.bestia.zone.message.decoder
import org.springframework.stereotype.Component

@Component
class PutCardsInAlbumHandler(private val albums: CardAlbums) : IoMessageHandler<PutCardsInAlbumCMSG> {

  override val wire = decoder(MessageCase.PUT_CARDS_IN_ALBUM) { accountId, envelope ->
    PutCardsInAlbumCMSG.fromBnet(accountId, envelope.putCardsInAlbum)
  }

  override fun handle(msg: PutCardsInAlbumCMSG): Boolean {
    albums.put(msg.playerId, msg.albumPlayerItemId, msg.cardPlayerItemIds)

    return true
  }
}
