package net.bestia.zone.postal.net

import net.bestia.zone.message.CMSG
import net.bestia.zone.util.EntityId

data class ForwardParcelCMSG(
  override val playerId: Long,
  val postmasterEntityId: EntityId,
  val parcelId: Long,
  /** False only asks the fee and the latest arrival. */
  val confirm: Boolean,
) : CMSG
