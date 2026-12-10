package net.bestia.zone.cards.net

import net.bestia.bnet.proto.PutCardsInAlbumCmsgProto
import net.bestia.zone.message.CMSG

data class PutCardsInAlbumCMSG(
  override val playerId: Long,
  val albumPlayerItemId: Long,
  val cardPlayerItemIds: List<Long>,
) : CMSG {
  companion object {
    fun fromBnet(accountId: Long, proto: PutCardsInAlbumCmsgProto.PutCardsInAlbumCMSG): PutCardsInAlbumCMSG {
      return PutCardsInAlbumCMSG(accountId, proto.albumPlayerItemId, proto.cardPlayerItemIdsList)
    }
  }
}
