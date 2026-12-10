package net.bestia.zone.cards.net

import net.bestia.bnet.proto.TakeCardsFromAlbumCmsgProto
import net.bestia.zone.message.CMSG

data class TakeCardsFromAlbumCMSG(
  override val playerId: Long,
  val albumPlayerItemId: Long,
  val cardUniqueIds: List<Long>,
) : CMSG {
  companion object {
    fun fromBnet(accountId: Long, proto: TakeCardsFromAlbumCmsgProto.TakeCardsFromAlbumCMSG): TakeCardsFromAlbumCMSG {
      return TakeCardsFromAlbumCMSG(accountId, proto.albumPlayerItemId, proto.cardUniqueIdsList)
    }
  }
}
