package net.bestia.zone.prop.net

import net.bestia.bnet.proto.DeviceTakeCmsgProto
import net.bestia.zone.message.CMSG
import net.bestia.zone.prop.device.DeviceTake

/** The player takes items out of their device into their master's bag. [take] is null for a message that names nothing. */
data class DeviceTakeCMSG(
  override val playerId: Long,
  val structureId: Long,
  val take: DeviceTake?,
) : CMSG {
  companion object {
    fun fromBnet(accountId: Long, take: DeviceTakeCmsgProto.DeviceTakeCMSG): DeviceTakeCMSG {
      val what = when (take.whatCase) {
        DeviceTakeCmsgProto.DeviceTakeCMSG.WhatCase.OUTPUT -> DeviceTake.Output(take.output)
        DeviceTakeCmsgProto.DeviceTakeCMSG.WhatCase.ALL_OUTPUT -> DeviceTake.AllOutput.takeIf { take.allOutput }
        DeviceTakeCmsgProto.DeviceTakeCMSG.WhatCase.INPUT -> DeviceTake.Input(take.input)
        else -> null
      }

      return DeviceTakeCMSG(playerId = accountId, structureId = take.structureId, take = what)
    }
  }
}
