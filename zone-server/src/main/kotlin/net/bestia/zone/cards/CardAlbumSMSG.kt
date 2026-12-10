package net.bestia.zone.cards

import net.bestia.bnet.proto.CardAlbumSmsgProto
import net.bestia.bnet.proto.EnvelopeProto
import net.bestia.zone.item.ecs.CopyOrigin
import net.bestia.zone.message.SMSG

data class CardAlbumSMSG(
  val albumPlayerItemId: Long,
  val capacity: Int,
  val cards: List<Card>,
) : SMSG {

  data class Card(val uniqueId: Long, val itemId: Long, val origin: CopyOrigin?)

  override fun toBnetEnvelope(): EnvelopeProto.Envelope {
    val album = CardAlbumSmsgProto.CardAlbumSMSG.newBuilder()
      .setAlbumPlayerItemId(albumPlayerItemId)
      .setCapacity(capacity)
    cards.forEach { card ->
      album.addCards(
        CardAlbumSmsgProto.CardAlbumSMSG.AlbumCard.newBuilder()
          .setUniqueId(card.uniqueId)
          .setItemId(card.itemId.toInt())
          .apply { card.origin?.let { setOrigin(it.toProto()) } }
      )
    }

    return EnvelopeProto.Envelope.newBuilder()
      .setCardAlbum(album)
      .build()
  }
}
