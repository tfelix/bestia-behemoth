package net.bestia.zone.townsfolk.net

import net.bestia.protocol.ConversationEndCmsgProto
import net.bestia.zone.message.CMSG
import net.bestia.zone.util.EntityId

/** The player is done talking to [targetEntityId]. */
data class ConversationEndCMSG(
  override val playerId: Long,
  val targetEntityId: EntityId,
) : CMSG {

  companion object {
    fun fromBnet(accountId: Long, msg: ConversationEndCmsgProto.ConversationEndCMSG): ConversationEndCMSG {
      return ConversationEndCMSG(playerId = accountId, targetEntityId = msg.entityId)
    }
  }
}
