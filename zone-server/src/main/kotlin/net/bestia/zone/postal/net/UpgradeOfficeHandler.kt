package net.bestia.zone.postal.net

import net.bestia.bnet.proto.EnvelopeProto.Envelope.MessageCase
import net.bestia.zone.ecs.core.World
import net.bestia.zone.message.OperationErrorSMSG
import net.bestia.zone.message.OutMessageProcessor
import net.bestia.zone.message.TickMessageHandler
import net.bestia.zone.message.decoder
import net.bestia.zone.postal.office.PostCounters
import net.bestia.zone.postal.office.PostOfficeDesk
import net.bestia.zone.postal.office.upgrade.OfficeUpgradeService
import net.bestia.zone.session.ConnectionInfoService
import org.springframework.stereotype.Component

/** The entity at the counter pays in and works, so a bestia standing there can raise the office too. */
@Component
class UpgradeOfficeHandler(
  private val connections: ConnectionInfoService,
  private val counters: PostCounters,
  private val upgrades: OfficeUpgradeService,
  private val desk: PostOfficeDesk,
  private val out: OutMessageProcessor,
) : TickMessageHandler<UpgradeOfficeCMSG> {

  override val wire = decoder(MessageCase.UPGRADE_OFFICE) { accountId, envelope ->
    UpgradeOfficeCMSG(accountId, envelope.upgradeOffice.postmasterEntityId)
  }

  override fun handle(world: World, msg: UpgradeOfficeCMSG): Boolean {
    val actor = connections.getActiveEntityId(msg.playerId)
    val counter = counters.inReach(world, msg.playerId, actor, msg.postmasterEntityId) ?: return true

    upgrades.toggle(world, actor, counter.entityId)?.let { out.sendToPlayer(msg.playerId, OperationErrorSMSG(it)) }
    desk.open(msg.playerId, counter)

    return true
  }
}
