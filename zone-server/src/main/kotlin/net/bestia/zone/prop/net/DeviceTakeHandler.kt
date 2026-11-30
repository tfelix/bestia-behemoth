package net.bestia.zone.prop.net

import net.bestia.bnet.proto.EnvelopeProto.Envelope.MessageCase
import net.bestia.bnet.proto.OperationErrorProto.OpError
import net.bestia.zone.ecs.core.World
import net.bestia.zone.message.OperationErrorSMSG
import net.bestia.zone.message.OutMessageProcessor
import net.bestia.zone.message.TickMessageHandler
import net.bestia.zone.message.decoder
import net.bestia.zone.prop.device.DeviceService
import net.bestia.zone.session.ConnectionInfoService
import org.springframework.stereotype.Component

/** Empties a device into the bag of the owner's master, whoever the owner is driving. */
@Component
class DeviceTakeHandler(
  private val connections: ConnectionInfoService,
  private val devices: DeviceService,
  private val outMessageProcessor: OutMessageProcessor,
) : TickMessageHandler<DeviceTakeCMSG> {

  override val wire = decoder(MessageCase.DEVICE_TAKE) { accountId, envelope ->
    DeviceTakeCMSG.fromBnet(accountId, envelope.deviceTake)
  }

  override fun handle(world: World, msg: DeviceTakeCMSG): Boolean {
    val masterEntityId = connections.getSelectedMasterEntityId(msg.playerId)

    val take = msg.take
    val refusal = if (take == null) OpError.DEVICE_NOT_POSSIBLE else devices.take(world, masterEntityId, msg.structureId, take)
    refusal?.let { outMessageProcessor.sendToPlayer(msg.playerId, OperationErrorSMSG(it)) }

    return true
  }
}
