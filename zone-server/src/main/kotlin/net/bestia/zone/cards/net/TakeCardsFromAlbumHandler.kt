package net.bestia.zone.cards.net

import net.bestia.bnet.proto.EnvelopeProto.Envelope.MessageCase
import net.bestia.zone.cards.CardAlbums
import net.bestia.zone.message.IoMessageHandler
import net.bestia.zone.message.decoder
import org.springframework.stereotype.Component

@Component
class TakeCardsFromAlbumHandler(private val albums: CardAlbums) : IoMessageHandler<TakeCardsFromAlbumCMSG> {

  override val wire = decoder(MessageCase.TAKE_CARDS_FROM_ALBUM) { accountId, envelope ->
    TakeCardsFromAlbumCMSG.fromBnet(accountId, envelope.takeCardsFromAlbum)
  }

  override fun handle(msg: TakeCardsFromAlbumCMSG): Boolean {
    albums.take(msg.playerId, msg.albumPlayerItemId, msg.cardUniqueIds)

    return true
  }
}
