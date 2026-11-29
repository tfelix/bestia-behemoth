package net.bestia.zone.faction.net

import net.bestia.bnet.proto.EnvelopeProto.Envelope.MessageCase
import net.bestia.zone.ecs.core.WorldView
import net.bestia.zone.faction.FactionConfig
import net.bestia.zone.faction.covenant.CovenantProgress
import net.bestia.zone.faction.covenant.FactionStandingSMSG
import net.bestia.zone.identity.ecs.FactionMembership
import net.bestia.zone.message.IoMessageHandler
import net.bestia.zone.message.OutMessageProcessor
import net.bestia.zone.message.decoder
import net.bestia.zone.session.ConnectionInfoService
import org.springframework.stereotype.Component

/** The Order window asks whenever it opens. Off the tick: the bars come from the tables. */
@Component
class RequestFactionStandingHandler(
  private val progress: CovenantProgress,
  private val config: FactionConfig,
  private val sessions: ConnectionInfoService,
  private val world: WorldView,
  private val out: OutMessageProcessor,
) : IoMessageHandler<RequestFactionStandingCMSG> {

  override val wire = decoder(MessageCase.REQUEST_FACTION_STANDING) { accountId, envelope ->
    RequestFactionStandingCMSG.fromBnet(accountId, envelope.requestFactionStanding)
  }

  override fun handle(msg: RequestFactionStandingCMSG): Boolean {
    val master = sessions.getSelectedMasterEntityId(msg.playerId)
    val membership = world.modify(master) { id -> get(id, FactionMembership::class) } ?: FactionMembership()

    out.sendToPlayer(msg.playerId, FactionStandingSMSG.of(membership, config, progress.current()))
    return true
  }
}
