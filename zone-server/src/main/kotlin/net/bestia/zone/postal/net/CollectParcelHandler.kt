package net.bestia.zone.postal.net

import net.bestia.bnet.proto.EnvelopeProto.Envelope.MessageCase
import net.bestia.zone.ecs.core.World
import net.bestia.zone.message.TickMessageHandler
import net.bestia.zone.message.decoder
import net.bestia.zone.postal.office.PostOfficeDesk
import net.bestia.zone.session.ConnectionInfoService
import net.bestia.zone.postal.office.PostCounters
import org.springframework.stereotype.Component

@Component
class CollectParcelHandler(
  private val connections: ConnectionInfoService,
  private val counters: PostCounters,
  private val desk: PostOfficeDesk,
) : TickMessageHandler<CollectParcelCMSG> {

  override val wire = decoder(MessageCase.COLLECT_PARCEL) { accountId, envelope ->
    val collect = envelope.collectParcel
    CollectParcelCMSG(accountId, collect.postmasterEntityId, collect.parcelId, collect.slotIdsList)
  }

  override fun handle(world: World, msg: CollectParcelCMSG): Boolean {
    val actor = connections.getActiveEntityId(msg.playerId)
    val counter = counters.inReach(world, msg.playerId, actor, msg.postmasterEntityId) ?: return true
    desk.collect(world, msg.playerId, counter, msg.parcelId, msg.slotIds)

    return true
  }
}
