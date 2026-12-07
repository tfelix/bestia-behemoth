package net.bestia.zone.postal.net

import net.bestia.zone.message.CMSG
import net.bestia.zone.util.EntityId

data class CollectParcelCMSG(
  override val playerId: Long,
  val postmasterEntityId: EntityId,
  val parcelId: Long,
  /** Empty takes everything that fits. */
  val slotIds: List<Long>,
) : CMSG
