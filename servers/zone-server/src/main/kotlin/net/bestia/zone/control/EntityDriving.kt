package net.bestia.zone.control

import net.bestia.zone.logout.ecs.DisconnectProtection
import net.bestia.zone.logout.ecs.LogoutIntent
import org.springframework.context.annotation.Lazy
import net.bestia.zone.master.bestia.OwnedBestiasPublisher
import net.bestia.zone.master.bestia.OwnedBestiaSpawnService
import net.bestia.zone.message.AccountTaskExecutor
import net.bestia.zone.session.ConnectionInfoService
import net.bestia.protocol.OperationErrorProto.OpError
import net.bestia.zone.ai.ecs.PlayerControlled
import net.bestia.zone.aoi.ActivePlayerAOIService
import net.bestia.zone.aoi.EntityVisibility
import net.bestia.zone.battle.ecs.attack.AttackCancelService
import net.bestia.zone.cluster.handoff.DrivenEntityHooks
import net.bestia.zone.ecs.core.World
import net.bestia.zone.ecs.core.modify
import net.bestia.zone.identity.ecs.ActivePlayer
import net.bestia.zone.master.FreshMemberships
import net.bestia.zone.master.OwnerComponentResync
import net.bestia.zone.message.OperationErrorSMSG
import net.bestia.zone.message.OutMessageProcessor
import net.bestia.zone.movement.ecs.Position
import net.bestia.zone.util.AccountId
import net.bestia.zone.util.EntityId
import org.springframework.stereotype.Component

/**
 * What marks the entity a player drives. Two things move together: [PlayerControlled] (what the AI leaves
 * alone) and [ActivePlayer] (what chunk streaming, visibility and spawning follow). The client only switches
 * once [ActiveEntitySMSG] arrives.
 */
@Component
class EntityDriving(
  private val attackCancelService: AttackCancelService,
  private val playerAOIService: ActivePlayerAOIService,
  private val outMessageProcessor: OutMessageProcessor,
  private val entityVisibility: EntityVisibility,
  private val sessions: ConnectionInfoService,
  private val inbox: AccountTaskExecutor,
  @Lazy private val ownedBestias: OwnedBestiaSpawnService,
  @Lazy private val ownedBestiasPublisher: OwnedBestiasPublisher,
  @Lazy private val freshMemberships: FreshMemberships,
) : DrivenEntityHooks {

  /** [entityId] looks after itself again. */
  fun release(world: World, entityId: EntityId) {
    world.modify(entityId) { id ->
      remove(id, PlayerControlled::class)
      remove(id, ActivePlayer::class)
    }
    // Its standing attack order was the player's, not its own, and AiActSystem will not be looking after
    // it either - AttackSystem does not care whether an entity is player-controlled.
    attackCancelService.cancelAttack(world, entityId)
  }

  /**
   * The player index is re-seated here because `ZoneEngine` only updates it when the anchor's position
   * changes, and the new one may be standing still.
   */
  fun take(world: World, accountId: AccountId, entityId: EntityId) {
    val at = world.modify(entityId) { id ->
      add(id, PlayerControlled)
      add(id, ActivePlayer)
      get(id, Position::class)?.toVec3L()
    }
    at?.let { playerAOIService.setEntityPosition(accountId, it) }
  }

  fun announce(world: World, accountId: AccountId, entityId: EntityId) {
    outMessageProcessor.sendToPlayer(accountId, ActiveEntitySMSG(entityId))
    // After the send, so the client already shows this entity when its components arrive on the flush.
    OwnerComponentResync.resync(world, entityId)
  }

  override fun released(world: World, accountId: Long, entityId: EntityId) {
    release(world, entityId)
    playerAOIService.removeEntityPosition(accountId)
  }

  /** A master that was leaving stays: its player is back. */
  override fun claimed(world: World, entityId: EntityId) {
    world.remove(entityId, LogoutIntent::class)
    world.remove(entityId, DisconnectProtection::class)
  }

  override fun taken(world: World, accountId: Long, entityId: EntityId) {
    take(world, accountId, entityId)
    // The client may never have seen what stands on this node, the entity it now drives included.
    entityVisibility.reannounce(accountId)
    entityVisibility.introduce(accountId, listOf(entityId))
    announce(world, accountId, entityId)

    val masterId = sessions.getMasterId(accountId)
    val drivesMaster = sessions.getSelectedMasterEntityId(accountId) == entityId
    inbox.onIo(accountId) {
      // As after a master select: the memberships the master missed while nobody played it, the bestias that
      // wait in the database for this ground, and a list for this node.
      if (drivesMaster) {
        val memberships = freshMemberships.of(masterId)
        inbox.onTick(accountId) { memberships?.putOn(this, entityId) }
        ownedBestias.bringBack(accountId, masterId)
      }
      ownedBestiasPublisher.publish(accountId)
    }
  }

  override fun notFound(accountId: Long) {
    outMessageProcessor.sendToPlayer(accountId, OperationErrorSMSG(OpError.SELECT_BESTIA_TOO_FAR))
  }
}
