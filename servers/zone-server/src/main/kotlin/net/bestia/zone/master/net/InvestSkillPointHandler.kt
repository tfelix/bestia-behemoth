package net.bestia.zone.master.net

import net.bestia.protocol.EnvelopeProto.Envelope.MessageCase
import net.bestia.zone.ecs.core.World
import net.bestia.zone.session.ConnectionInfoService
import net.bestia.zone.message.TickMessageHandler
import net.bestia.zone.message.decoder
import org.springframework.stereotype.Component
import net.bestia.zone.master.skill.SkillPointInvestment
import net.bestia.zone.master.skill.SkillPointSpending

/**
 * Handles a client request to spend one or more skill points across one or more nodes of the
 * master's skill tree in a single batch.
 */
@Component
class InvestSkillPointHandler(
  private val spending: SkillPointSpending,
  private val connectionInfoService: ConnectionInfoService,
) : TickMessageHandler<InvestSkillPointCMSG> {
  override val wire = decoder(MessageCase.INVEST_SKILL_POINT) { accountId, envelope ->
    InvestSkillPointCMSG.fromBnet(accountId, envelope.investSkillPoint)
  }

  override fun handle(world: World, msg: InvestSkillPointCMSG): Boolean {
    val masterEntityId = connectionInfoService.getSelectedMasterEntityId(msg.playerId)
    val investments = msg.investedPoints.map { SkillPointInvestment(it.attackId, it.amount) }
    spending.spend(world, msg.playerId, masterEntityId, investments)

    return true
  }
}
