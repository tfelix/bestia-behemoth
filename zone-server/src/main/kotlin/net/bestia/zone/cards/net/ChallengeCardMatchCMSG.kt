package net.bestia.zone.cards.net

import net.bestia.bnet.proto.ChallengeCardMatchCmsgProto
import net.bestia.zone.message.CMSG
import net.bestia.zone.util.EntityId

data class ChallengeCardMatchCMSG(
  override val playerId: Long,
  val targetEntityId: EntityId,
  val deckId: Long,
) : CMSG {
  companion object {
    fun fromBnet(accountId: Long, proto: ChallengeCardMatchCmsgProto.ChallengeCardMatchCMSG): ChallengeCardMatchCMSG {
      return ChallengeCardMatchCMSG(accountId, proto.targetEntityId, proto.deckId)
    }
  }
}
