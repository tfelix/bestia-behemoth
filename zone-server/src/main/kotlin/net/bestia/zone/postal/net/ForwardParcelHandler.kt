package net.bestia.zone.postal.net

import net.bestia.bnet.proto.EnvelopeProto.Envelope.MessageCase
import net.bestia.zone.ecs.core.World
import net.bestia.zone.message.TickMessageHandler
import net.bestia.zone.message.decoder
import net.bestia.zone.postal.office.PostCounters
import net.bestia.zone.postal.office.PostOfficeDesk
import net.bestia.zone.session.ConnectionInfoService
import org.springframework.stereotype.Component

@Component
class ForwardParcelHandler(
  private val connections: ConnectionInfoService,
  private val counters: PostCounters,
  private val desk: PostOfficeDesk,
) : TickMessageHandler<ForwardParcelCMSG> {

  override val wire = decoder(MessageCase.FORWARD_PARCEL) { accountId, envelope ->
    val forward = envelope.forwardParcel
    ForwardParcelCMSG(accountId, forward.postmasterEntityId, forward.parcelId, forward.confirm)
  }

  override fun handle(world: World, msg: ForwardParcelCMSG): Boolean {
    val actor = connections.getActiveEntityId(msg.playerId)
    val counter = counters.inReach(world, msg.playerId, actor, msg.postmasterEntityId) ?: return true
    desk.forward(msg.playerId, counter, msg.parcelId, msg.confirm)

    return true
  }
}
