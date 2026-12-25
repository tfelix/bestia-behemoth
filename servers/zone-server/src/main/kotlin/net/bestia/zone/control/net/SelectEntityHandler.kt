package net.bestia.zone.control.net

import io.github.oshai.kotlinlogging.KotlinLogging
import net.bestia.protocol.EnvelopeProto.Envelope.MessageCase
import net.bestia.protocol.OperationErrorProto.OpError
import net.bestia.zone.message.OperationErrorSMSG
import net.bestia.zone.identity.ecs.ActivePlayer
import net.bestia.zone.identity.ecs.PartyMembership
import net.bestia.zone.party.PartyRosterPublisher
import net.bestia.zone.ecs.core.World
import net.bestia.zone.session.ConnectionInfoService
import net.bestia.zone.session.EntityNotOwnedSessionException
import net.bestia.zone.message.OutMessageProcessor
import net.bestia.zone.message.TickMessageHandler
import net.bestia.zone.message.decoder
import net.bestia.zone.util.AccountId
import org.springframework.stereotype.Component
import net.bestia.zone.cluster.handoff.SessionSwitch
import net.bestia.zone.control.EntityDriving

/**
 * Hands the player's control to another entity they own - one of their bestia, or their master again.
 *
 * The session's active entity (what every handler acts on) moves together with the markers of [EntityDriving].
 * An entity that another node simulates takes the session to that node ([SessionSwitch]).
 */
@Component
class SelectEntityHandler(
  private val connectionInfoService: ConnectionInfoService,
  private val driving: EntityDriving,
  private val sessionSwitch: SessionSwitch,
  private val outMessageProcessor: OutMessageProcessor,
  private val partyRosterPublisher: PartyRosterPublisher,
) : TickMessageHandler<SelectEntityCMSG> {
  override val wire = decoder(MessageCase.SELECT_ACTIVE_ENTITY) { accountId, envelope ->
    SelectEntityCMSG(accountId, envelope.selectActiveEntity.entityId)
  }

  override fun handle(world: World, msg: SelectEntityCMSG): Boolean {
    if (!world.isAlive(msg.entityId) || world.isGhost(msg.entityId)) {
      return driveOnAnotherNode(world, msg)
    }

    // Read before switching: this is the entity that is about to stop being driven and start looking after
    // itself again.
    val previous = runCatching { connectionInfoService.getActiveEntityId(msg.playerId) }.getOrNull()

    try {
      connectionInfoService.activateEntity(msg.playerId, msg.entityId)
    } catch (e: EntityNotOwnedSessionException) {
      LOG.warn { "Can not select entity, no entity ${msg.entityId} found for player ${msg.playerId}" }
      return false
    }

    // The session alone does not say it: a player who lost the bestia they drove acts as the master, undriven.
    if (previous != msg.entityId || !world.has(msg.entityId, ActivePlayer::class)) {
      previous?.takeIf { it != msg.entityId }?.let { driving.release(world, it) }
      driving.take(world, msg.playerId, msg.entityId)
      tellParty(world, msg.playerId)
    }
    driving.announce(world, msg.playerId, msg.entityId)

    return true
  }

  /** Whether the entity is the player's is for the node that simulates it to say: this node does not know it. */
  private fun driveOnAnotherNode(world: World, msg: SelectEntityCMSG): Boolean {
    val isOnItsWay = connectionInfoService.hasActiveSession(msg.playerId) &&
        sessionSwitch.driveElsewhere(world, msg.playerId, msg.entityId)
    if (!isOnItsWay) {
      outMessageProcessor.sendToPlayer(msg.playerId, OperationErrorSMSG(OpError.SELECT_BESTIA_TOO_FAR))
    }

    return isOnItsWay
  }

  /** The party's window shows what each member plays, so a switch is a roster change. */
  private fun tellParty(world: World, accountId: AccountId) {
    val masterEntityId = runCatching { connectionInfoService.getSelectedMasterEntityId(accountId) }.getOrNull() ?: return
    val partyId = world.get(masterEntityId, PartyMembership::class)?.partyId ?: return

    partyRosterPublisher.request(partyId)
  }

  companion object {
    private val LOG = KotlinLogging.logger { }
  }
}
