package net.bestia.zone.cards.net

import net.bestia.bnet.proto.OpenCardAlbumCmsgProto
import net.bestia.zone.message.CMSG

data class OpenCardAlbumCMSG(
  override val playerId: Long,
  val albumPlayerItemId: Long,
) : CMSG {
  companion object {
    fun fromBnet(accountId: Long, proto: OpenCardAlbumCmsgProto.OpenCardAlbumCMSG): OpenCardAlbumCMSG {
      return OpenCardAlbumCMSG(accountId, proto.albumPlayerItemId)
    }
  }
}
