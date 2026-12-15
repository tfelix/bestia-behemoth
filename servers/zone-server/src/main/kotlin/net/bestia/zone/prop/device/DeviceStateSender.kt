package net.bestia.zone.prop.device

import net.bestia.zone.message.OutMessageProcessor
import net.bestia.zone.prop.StructureEntry
import org.springframework.stereotype.Component

/** Tells a device's owner what it holds now, while they are online. Nobody else may see it. */
@Component
class DeviceStateSender(
  private val outMessageProcessor: OutMessageProcessor,
) {

  fun send(device: StructureEntry, view: DeviceView, opened: Boolean = false) {
    val accountId = device.ownerAccountId ?: return

    outMessageProcessor.sendToPlayer(accountId, DeviceStateSMSG(device.id, device.kind, view, opened))
  }
}
