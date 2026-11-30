package net.bestia.zone.prop.net

import net.bestia.bnet.proto.EnvelopeProto.Envelope.MessageCase
import net.bestia.zone.ecs.core.World
import net.bestia.zone.message.OperationErrorSMSG
import net.bestia.zone.message.OutMessageProcessor
import net.bestia.zone.message.TickMessageHandler
import net.bestia.zone.message.decoder
import net.bestia.zone.prop.device.DeviceService
import net.bestia.zone.session.ConnectionInfoService
import org.springframework.stereotype.Component

/** Loads a device from the bag of the owner's master, whoever the owner is driving. */
@Component
class DeviceLoadHandler(
  private val connections: ConnectionInfoService,
  private val devices: DeviceService,
  private val outMessageProcessor: OutMessageProcessor,
) : TickMessageHandler<DeviceLoadCMSG> {

  override val wire = decoder(MessageCase.DEVICE_LOAD) { accountId, envelope ->
    DeviceLoadCMSG.fromBnet(accountId, envelope.deviceLoad)
  }

  override fun handle(world: World, msg: DeviceLoadCMSG): Boolean {
    val masterEntityId = connections.getSelectedMasterEntityId(msg.playerId)

    devices.load(world, masterEntityId, msg.structureId, msg.input, msg.itemId, msg.amount, msg.uniqueId)
      ?.let { outMessageProcessor.sendToPlayer(msg.playerId, OperationErrorSMSG(it)) }

    return true
  }
}
