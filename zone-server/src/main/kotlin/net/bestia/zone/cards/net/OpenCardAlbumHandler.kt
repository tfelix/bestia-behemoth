package net.bestia.zone.cards.net

import net.bestia.bnet.proto.EnvelopeProto.Envelope.MessageCase
import net.bestia.zone.cards.CardAlbums
import net.bestia.zone.message.IoMessageHandler
import net.bestia.zone.message.decoder
import org.springframework.stereotype.Component

@Component
class OpenCardAlbumHandler(private val albums: CardAlbums) : IoMessageHandler<OpenCardAlbumCMSG> {

  override val wire = decoder(MessageCase.OPEN_CARD_ALBUM) { accountId, envelope ->
    OpenCardAlbumCMSG.fromBnet(accountId, envelope.openCardAlbum)
  }

  override fun handle(msg: OpenCardAlbumCMSG): Boolean {
    albums.open(msg.playerId, msg.albumPlayerItemId)

    return true
  }
}
