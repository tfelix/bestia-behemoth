package net.bestia.zone.cluster.handoff

import net.bestia.zone.cluster.relay.MovingSessions
import net.bestia.zone.ecs.core.World
import net.bestia.zone.identity.ecs.Account
import net.bestia.zone.identity.ecs.OwnedBestia
import net.bestia.zone.message.AccountTaskExecutor
import net.bestia.zone.session.AccountLeftNodeEvent
import net.bestia.zone.session.ConnectionInfoService
import net.bestia.zone.session.HttpTicketService
import net.bestia.zone.util.EntityId
import net.bestia.zone.world.stream.ChunkStreamSystem
import net.bestia.zone.world.stream.ChunkSubscriptionService
import org.springframework.context.ApplicationEventPublisher
import org.springframework.stereotype.Component
import java.util.concurrent.CompletableFuture

/**
 * Takes a player's session out of this node and sets one up here: who plays which master, and which chunks the
 * client holds. The connection is not touched, the client does not select its master again.
 */
@Component
class PlayedSessions(
  private val sessions: ConnectionInfoService,
  private val subscriptions: ChunkSubscriptionService,
  private val stream: ChunkStreamSystem,
  private val tickets: HttpTicketService,
  private val moving: MovingSessions,
  private val inbox: AccountTaskExecutor,
  private val events: ApplicationEventPublisher,
) {

  /**
   * On the tick. From now on this node keeps what the client sends, and streams it nothing.
   *
   * @param travelling the entities that leave; an owned bestia that stays is not in the image
   */
  fun leave(accountId: Long, travelling: Set<EntityId>, gatewayNodeId: Int): SessionImage {
    val masterId = sessions.getMasterId(accountId)
    val image = SessionImage(
      accountId = accountId,
      authorities = sessions.getGrantedAuthorities(accountId),
      httpTicket = tickets.ticketFor(accountId),
      gatewayNodeId = gatewayNodeId,
      masterId = masterId,
      masterEntityId = sessions.getSelectedMasterEntityId(accountId),
      activeEntityId = sessions.getActiveEntityId(accountId),
      owned = sessions.getOwnedEntitiesByMaster(accountId, masterId).filter { it.entityId in travelling },
      announced = subscriptions.announcedTo(accountId).toList(),
      sent = subscriptions.sentTo(accountId).toList(),
    )
    moving.leaves(accountId)
    stream.movedAway(accountId)

    return image
  }

  /** Off the tick, as a disconnect is handled: whoever listens may write to the database. */
  fun endHere(accountId: Long): CompletableFuture<Unit> {
    return inbox.onIo(accountId) {
      sessions.removeSession(accountId)
      events.publishEvent(AccountLeftNodeEvent(this, accountId))
    }
  }

  /**
   * On the tick, after the entities of [session] are in the world. A second call for the same session changes
   * nothing but asks the owners of its foreign chunks for them once more.
   *
   * @return done when the session is known here; whoever listens to a master coming online ran by then
   */
  fun settle(world: World, session: SessionImage): CompletableFuture<Unit> {
    val accountId = session.accountId
    // The image names the bestias that travel. Those the master left on this node earlier wait for it here.
    val owned = session.owned.toSet() + OwnedBestia.ownedBy(world, session.masterId)
    subscriptions.applyManifest(accountId, added = session.announced, removed = emptyList(), reset = false)
    val held = subscriptions.sentTo(accountId)
    // A chunk of this node the client watched from its old node is held already. The others are new here.
    session.sent.filterNot { it in held }.forEach { subscriptions.markSent(accountId, it) }

    return inbox.onIo(accountId) {
      tickets.adopt(accountId, session.httpTicket)
      sessions.registerAuthenticatedConnection(accountId, session.authorities)
      sessions.activateSession(accountId, session.masterId, session.masterEntityId, owned)
      if (session.activeEntityId != session.masterEntityId) sessions.activateEntity(accountId, session.activeEntityId)
    }
  }

  /** A bestia that came to this node alone is a part of the session of its master, if that is played here. */
  fun joins(world: World, bestiaId: EntityId) {
    val bestia = world.get(bestiaId, OwnedBestia::class) ?: return
    val accountId = world.get(bestiaId, Account::class)?.accountId ?: return
    if (!sessions.isPlaying(accountId, bestia.masterId)) return

    sessions.registerPlayerBestiaEntity(accountId, bestia.masterId, bestia.playerBestiaId, bestiaId)
  }

  /** A bestia that leaves this node alone is no part of the session here any more. */
  fun lets(world: World, accountId: Long, bestiaId: EntityId) {
    val bestia = world.get(bestiaId, OwnedBestia::class) ?: return

    sessions.unregisterPlayerBestiaEntity(accountId, bestia.masterId, bestia.playerBestiaId)
  }
}
