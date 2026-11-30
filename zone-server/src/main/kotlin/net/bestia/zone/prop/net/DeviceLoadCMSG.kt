package net.bestia.zone.prop.net

import net.bestia.bnet.proto.DeviceLoadCmsgProto
import net.bestia.zone.message.CMSG

/** The player puts items from their master's bag into one input of their device. */
data class DeviceLoadCMSG(
  override val playerId: Long,
  val structureId: Long,
  val input: Int,
  val itemId: Long,
  val amount: Int,
  /** The instance of a unique item, or 0 for a pile. */
  val uniqueId: Long,
) : CMSG {
  companion object {
    fun fromBnet(accountId: Long, load: DeviceLoadCmsgProto.DeviceLoadCMSG): DeviceLoadCMSG {
      return DeviceLoadCMSG(
        playerId = accountId,
        structureId = load.structureId,
        input = load.input,
        itemId = load.itemId.toLong(),
        amount = load.amount,
        uniqueId = load.uniqueId,
      )
    }
  }
}
