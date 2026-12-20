package net.bestia.zone.master.net

import net.bestia.zone.master.status.StatusPointSpending
import net.bestia.protocol.EnvelopeProto.Envelope.MessageCase
import net.bestia.zone.ecs.core.World
import net.bestia.zone.session.ConnectionInfoService
import net.bestia.zone.message.TickMessageHandler
import net.bestia.zone.message.decoder
import org.springframework.stereotype.Component
import net.bestia.zone.master.status.StatusPointInvestment

/**
 * Handles a client request to spend one or more status points across one or more base status
 * attributes in a single batch.
 */
@Component
class InvestStatusPointHandler(
  private val spending: StatusPointSpending,
  private val connectionInfoService: ConnectionInfoService,
) : TickMessageHandler<InvestStatusPointCMSG> {
  override val wire = decoder(MessageCase.INVEST_STATUS_POINT) { accountId, envelope ->
    InvestStatusPointCMSG.fromBnet(accountId, envelope.investStatusPoint)
  }

  override fun handle(world: World, msg: InvestStatusPointCMSG): Boolean {
    val masterEntityId = connectionInfoService.getSelectedMasterEntityId(msg.playerId)
    val investments = msg.investedPoints.map { StatusPointInvestment(it.attribute, it.amount) }

    spending.spend(world, msg.playerId, masterEntityId, investments)

    return true
  }
}
