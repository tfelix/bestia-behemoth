package net.bestia.zone.faction.net

import net.bestia.bnet.proto.RequestFactionStandingCmsgProto
import net.bestia.zone.message.CMSG

data class RequestFactionStandingCMSG(
  override val playerId: Long,
) : CMSG {
  companion object {
    fun fromBnet(
      accountId: Long,
      @Suppress("UNUSED_PARAMETER") proto: RequestFactionStandingCmsgProto.RequestFactionStandingCMSG,
    ): RequestFactionStandingCMSG {
      return RequestFactionStandingCMSG(playerId = accountId)
    }
  }
}
