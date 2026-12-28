package net.bestia.zone.control.net

import net.bestia.zone.battle.ecs.skill.Casting
import net.bestia.zone.battle.ecs.status.CombatStats
import io.github.oshai.kotlinlogging.KotlinLogging
import java.util.Random
import net.bestia.protocol.EnvelopeProto.Envelope.MessageCase
import net.bestia.protocol.OperationErrorProto.OpError
import net.bestia.zone.battle.ActionGuard
import net.bestia.zone.battle.UnrulyGuard
import net.bestia.zone.battle.ActionReactions
import net.bestia.zone.battle.attack.ThreadLocalRandomSource
import net.bestia.zone.battle.ecs.attack.AttackCancelService
import net.bestia.zone.battle.ecs.effects.StatusEffects
import net.bestia.zone.battle.ecs.skill.CastCancelService
import net.bestia.zone.battle.status.ActionLock
import net.bestia.zone.battle.status.EntityAction
import net.bestia.zone.battle.status.StatusEffectId
import net.bestia.zone.cartography.chart.ChartedStops
import net.bestia.zone.control.ClientLeg
import net.bestia.zone.control.MoveRequestRateLimit
import net.bestia.zone.ecs.core.World
import net.bestia.zone.entity.ecs.Animation
import net.bestia.zone.entity.ecs.DeadActionGuard
import net.bestia.zone.geometry.Vec3L
import net.bestia.zone.logout.ecs.LogoutCancelService
import net.bestia.zone.message.OperationErrorSMSG
import net.bestia.zone.message.OutMessageProcessor
import net.bestia.zone.message.TickMessageHandler
import net.bestia.zone.message.decoder
import net.bestia.zone.movement.ecs.Path
import net.bestia.zone.movement.ecs.Position
import net.bestia.zone.movement.ecs.Teleporting
import net.bestia.zone.session.ConnectionInfoService
import net.bestia.zone.travel.JourneyOrder
import net.bestia.zone.travel.JourneyService
import net.bestia.zone.util.EntityId
import org.springframework.stereotype.Component

/**
 * Moves one of the player's own entities: stops it, or sends it on a journey through the waypoints.
 *
 * Any owned entity, not only the one being driven: selecting another one and moving it is already open to a
 * client, so naming the entity grants nothing new. What the server owns is every step - the journey plans them,
 * and the client's own first steps are only walked when each one is valid; see [ClientLeg].
 */
@Component
class MoveEntityHandler(
  private val connectionInfoService: ConnectionInfoService,
  private val logoutCancelService: LogoutCancelService,
  private val castCancelService: CastCancelService,
  private val attackCancelService: AttackCancelService,
  private val deadActionGuard: DeadActionGuard,
  private val actionGuard: ActionGuard,
  private val unrulyGuard: UnrulyGuard,
  private val rateLimit: MoveRequestRateLimit,
  private val journeys: JourneyService,
  private val clientLeg: ClientLeg,
  private val chartedStops: ChartedStops,
  private val outMessageProcessor: OutMessageProcessor,
  private val actionReactions: ActionReactions = ActionReactions.NONE,
  private val random: Random = ThreadLocalRandomSource,
) : TickMessageHandler<MoveEntityCMSG> {
  override val wire = decoder(MessageCase.MOVE_ENTITY) { accountId, envelope ->
    MoveEntityCMSG.fromBnet(accountId, envelope.moveEntity)
  }

  override fun handle(world: World, msg: MoveEntityCMSG): Boolean {
    val id = msg.entityId

    if (!isOwnedBy(msg.playerId, id)) {
      LOG.warn { "Account ${msg.playerId} tried to move entity $id, which it does not own" }
      return true
    }

    // Before the cancels: a corpse expresses no intent, so it must not even abort its own logout.
    if (deadActionGuard.refuses(world, id, "move")) return true

    // The body stands still while a teleport's vanish plays; walking would only be thrown away on landing.
    if (world.has(id, Teleporting::class)) return true

    // Before the cancels too: a stunned body keeps the cast its stun already broke off, and no more.
    if (actionGuard.refuses(world, id, ActionLock.MOVE)) return true

    // A bestia far above its master's level may refuse; its own AI walks it meanwhile.
    if (unrulyGuard.refuses(world, msg.playerId, id)) return true

    // A cast holds its caster in place until it ends. The empty stop gets through: it calls the cast off.
    if (msg.waypoints.isNotEmpty() && Casting.holdsInPlace(world, id)) return true

    return carryOut(world, if (isConfused(world, id)) strayed(world, msg) else msg)
  }

  /** @return whether the message is done with */
  private fun carryOut(world: World, msg: MoveEntityCMSG): Boolean {
    val id = msg.entityId

    cancelWhatMovingInterrupts(world, msg.playerId, id)

    // After the cancels, so a spammed click still counts as intent and cannot be used to keep a craft alive.
    if (!rateLimit.spend(msg.playerId)) {
      LOG.debug { "Dropping move for account ${msg.playerId}: over its request rate" }
      return true
    }

    if (journeys.hasTooManyStops(msg.waypoints)) {
      LOG.warn { "Account ${msg.playerId} asked for a journey with ${msg.waypoints.size} stops, ignoring it" }
      return true
    }

    // Before append as well as start: a stop added in a lake is as unreachable as a first one.
    if (journeys.isAnyInWater(msg.waypoints)) {
      outMessageProcessor.sendToPlayer(msg.playerId, OperationErrorSMSG(OpError.TRAVEL_DESTINATION_IN_WATER))
      return true
    }

    // A route into fog is refused; walking there click by click is not.
    if (msg.waypoints.isNotEmpty() && !areCharted(world, msg)) {
      outMessageProcessor.sendToPlayer(msg.playerId, OperationErrorSMSG(OpError.JOURNEY_UNCHARTED))
      return true
    }

    // A stop is no step, so standing still in hiding stays hidden.
    if (msg.waypoints.isNotEmpty()) actionReactions.notifyActed(world, id, EntityAction.MOVED)

    when {
      msg.waypoints.isEmpty() -> stop(world, id)
      msg.append && journeys.append(world, id, msg.waypoints) -> Unit
      startJourney(world, msg) -> clientLeg.adopt(world, id, msg.firstLeg, msg.click)
    }

    return true
  }

  /**
   * Any move counts as activity and aborts a pending logout, even the empty stop the logout's Cancel button
   * sends. Channelling and crafting are stationary, and walking away is how a fight is called off.
   */
  private fun cancelWhatMovingInterrupts(world: World, accountId: Long, id: EntityId) {
    runCatching { connectionInfoService.getActiveEntityId(accountId) }.getOrNull()
      ?.let { logoutCancelService.cancelLogout(world, it) }
    // A caster who learned to move while casting keeps the cast; a channel and a craft still break.
    if ((world.get(id, CombatStats::class)?.values?.castMovePercent ?: 0) > 0 && world.has(id, Casting::class)) {
      castCancelService.cancelChannel(world, id)
    } else {
      castCancelService.cancelCast(world, id)
    }
    castCancelService.cancelCraft(world, id)
    attackCancelService.cancelAttack(world, id)
    // Standing up from a sit, on this tick rather than when EmoteSystem sees the path.
    world.get(id, Animation::class)?.endEmote()
  }

  private fun areCharted(world: World, msg: MoveEntityCMSG): Boolean {
    val masterEntityId = runCatching { connectionInfoService.getSelectedMasterEntityId(msg.playerId) }.getOrNull()
      ?: return false

    return chartedStops.areCharted(world, msg.entityId, masterEntityId, msg.waypoints)
  }

  private fun isConfused(world: World, id: EntityId): Boolean {
    return world.get(id, StatusEffects::class)?.hasEffect(StatusEffectId.CONFUSED.id) ?: false
  }

  /** A confused body sets off for a random tile nearby, whatever was asked, and the client's own steps are void. */
  private fun strayed(world: World, request: MoveEntityCMSG): MoveEntityCMSG {
    if (request.waypoints.isEmpty()) return request
    val from = world.get(request.entityId, Position::class)?.toVec3L() ?: return request

    val stray = Vec3L(
      from.x + random.nextInt(-CONFUSED_STRAY_TILES, CONFUSED_STRAY_TILES + 1),
      from.y + random.nextInt(-CONFUSED_STRAY_TILES, CONFUSED_STRAY_TILES + 1),
      from.z
    )

    return request.copy(waypoints = listOf(stray), append = false, firstLeg = emptyList(), routeKey = null)
  }

  /** @return whether it set off */
  private fun startJourney(world: World, msg: MoveEntityCMSG): Boolean {
    val name = msg.name.trim().take(MAX_NAME_LENGTH).ifEmpty { null }
    return journeys.start(
      world, msg.entityId, msg.waypoints, JourneyOrder.PLAYER, name, msg.routeKey, click = msg.click
    ) == null
  }

  private fun stop(world: World, id: EntityId) {
    journeys.cancel(world, id)
    world.remove(id, Path::class)
  }

  private fun isOwnedBy(accountId: Long, id: EntityId): Boolean {
    val masterId = connectionInfoService.activeMasterIdOf(accountId) ?: return false
    if (connectionInfoService.getSelectedMasterEntityId(accountId) == id) return true
    return connectionInfoService.getOwnedEntitiesByMaster(accountId, masterId).any { it.entityId == id }
  }

  companion object {
    private val LOG = KotlinLogging.logger { }

    /** Matches what a saved route may be called. */
    private const val MAX_NAME_LENGTH = 40

    const val CONFUSED_STRAY_TILES = 4
  }
}
