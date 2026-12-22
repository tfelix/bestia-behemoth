package net.bestia.zone.cluster.handoff

import net.bestia.zone.cluster.ghost.GhostMirror
import net.bestia.zone.cluster.ghost.GhostImage
import net.bestia.zone.cluster.ghost.GhostFeed
import net.bestia.protocol.EnvelopeProto.Envelope
import net.bestia.zone.cluster.link.LinkSelf
import net.bestia.zone.cluster.link.LinkTopic
import net.bestia.zone.cluster.link.NodeLink
import net.bestia.zone.cluster.relay.GatewayRoutes
import net.bestia.zone.cluster.relay.MovingSessions
import net.bestia.zone.cluster.relay.RelayCodec
import net.bestia.zone.cluster.relay.RelayMessage
import net.bestia.zone.cluster.relay.RemoteSessions
import net.bestia.zone.cluster.watch.RemoteWatchers
import net.bestia.zone.message.ClientSockets
import net.bestia.zone.session.LocalClientInbound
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
  private val self: LinkSelf,
  private val link: NodeLink,
  private val routes: GatewayRoutes,
  private val remote: RemoteSessions,
  private val watchers: RemoteWatchers,
  private val sockets: ClientSockets,
  private val inbound: LocalClientInbound,
  private val ghosts: GhostFeed,
  private val mirror: GhostMirror,
) {

  /** The node that holds the connection of [accountId]. */
  fun gatewayOf(accountId: Long): Int {
    return remote.gatewayOf(accountId)?.nodeId ?: self.nodeId
  }

  /**
   * The new node's side, before the session is set up: what its entities cause is sent to the client from the
   * first moment.
   *
   * @return false when the node that holds the client's connection cannot be reached from here
   */
  fun arrives(session: SessionImage, fromNodeId: Int): Boolean {
    val accountId = session.accountId
    if (session.gatewayNodeId == self.nodeId) {
      routes.forget(accountId)
    } else {
      val gateway = link.connectedPeers().firstOrNull { it.nodeId == session.gatewayNodeId } ?: return false
      remote.connected(accountId, gateway)
    }
    watchers.playsHereNow(accountId)
    moving.arrivesFrom(accountId, fromNodeId)

    return true
  }

  /** The new node's side: the node with the connection sends the client's messages here from now on. */
  fun tellGateway(session: SessionImage) {
    if (session.gatewayNodeId == self.nodeId) return

    val moved = RelayMessage.Connected(session.accountId, session.authorities, session.httpTicket)
    link.send(session.gatewayNodeId, LinkTopic.CLIENT_MOVED, RelayCodec.encode(moved))
  }

  /** The old node's side: [nodeId] has the session, and gets what the client sent meanwhile. */
  fun playsOn(session: SessionImage, nodeId: Int) {
    val accountId = session.accountId
    if (session.gatewayNodeId != self.nodeId) {
      remote.gatewayOf(accountId)?.let { remote.disconnected(accountId, it) }
    } else if (sockets.isConnected(accountId)) {
      routes.route(accountId, nodeId, session.authorities)
    }
    moving.arrivedOn(accountId, nodeId)
  }

  /** The old node's side: no node took the session, so it is played here again, with what the client sent meanwhile. */
  fun backHere(world: World, session: SessionImage): CompletableFuture<Unit> {
    return settle(world, session).whenComplete { _, _ ->
      moving.cameBack(session.accountId).forEach { inbound.received(session.accountId, Envelope.parseFrom(it)) }
    }
  }


  /**
   * On the tick. From now on this node keeps what the client sends, and streams it nothing.
   *
   * @param travelling the entities that leave; an owned bestia that stays is not in the image
   */
  fun leave(world: World, accountId: Long, travelling: Set<EntityId>, gatewayNodeId: Int): SessionImage {
    val masterId = sessions.getMasterId(accountId)
    val masterEntityId = sessions.getSelectedMasterEntityId(accountId)
    val image = SessionImage(
      accountId = accountId,
      authorities = sessions.getGrantedAuthorities(accountId),
      httpTicket = tickets.ticketFor(accountId),
      gatewayNodeId = gatewayNodeId,
      masterId = masterId,
      masterEntityId = masterEntityId,
      activeEntityId = sessions.getActiveEntityId(accountId),
      owned = sessions.getOwnedEntitiesByMaster(accountId, masterId).filter { it.entityId in travelling },
      announced = subscriptions.announcedTo(accountId).toList(),
      sent = subscriptions.sentTo(accountId).toList(),
      masterCopy = if (masterEntityId in travelling) null else copyOf(world, masterEntityId),
    )
    moving.leaves(accountId)
    stream.movedAway(accountId)

    return image
  }

  /**
   * A session for a master that another node simulates, made on the node the player selected it on. From now
   * on this node keeps what the client sends.
   */
  fun fresh(accountId: Long, masterId: Long, masterEntityId: EntityId, moveId: Long): SessionImage {
    val image = SessionImage(
      accountId = accountId,
      authorities = sessions.getGrantedAuthorities(accountId),
      httpTicket = tickets.ticketFor(accountId),
      gatewayNodeId = gatewayOf(accountId),
      masterId = masterId,
      masterEntityId = masterEntityId,
      activeEntityId = masterEntityId,
      owned = emptyList(),
      announced = subscriptions.announcedTo(accountId).toList(),
      sent = subscriptions.sentTo(accountId).toList(),
      moveId = moveId,
    )
    moving.leaves(accountId)

    return image
  }

  /** No node took a [fresh] session: the client is served here again, with what it sent meanwhile. */
  fun stays(accountId: Long) {
    moving.cameBack(accountId).forEach { inbound.received(accountId, Envelope.parseFrom(it)) }
  }

  private fun copyOf(world: World, masterEntityId: EntityId): MasterCopy? {
    if (!world.isAlive(masterEntityId)) return null
    val image = ghosts.encodedImageOf(world, masterEntityId) ?: return null

    return MasterCopy(world.ghostOwnerOf(masterEntityId) ?: self.nodeId, image)
  }

  /**
   * On the tick. Ends a session that came here without its entities and that its old node took back. Nothing
   * the client sent is kept.
   */
  fun abandon(accountId: Long): CompletableFuture<Unit> {
    stream.movedAway(accountId)
    remote.gatewayOf(accountId)?.let { remote.disconnected(accountId, it) }

    return endHere(accountId)
  }

  /** Off the tick, as a disconnect is handled: whoever listens may write to the database. */
  fun endHere(accountId: Long): CompletableFuture<Unit> {
    return inbox.onSessionChange(accountId) {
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
    // A master that lives here, or whose copy is here already, is not touched.
    session.masterCopy?.takeIf { it.ownerNodeId != self.nodeId }?.let { mirror.show(world, it.ownerNodeId, GhostImage.decode(it.image)) }
    // The image names the bestias that travel. Those the master left on this node earlier wait for it here.
    val owned = session.owned.toSet() + OwnedBestia.ownedBy(world, session.masterId)
    subscriptions.applyManifest(accountId, added = session.announced, removed = emptyList(), reset = false)
    val held = subscriptions.sentTo(accountId)
    // A chunk of this node the client watched from its old node is held already. The others are new here.
    session.sent.filterNot { it in held }.forEach { subscriptions.markSent(accountId, it) }

    // Not in the inbox, where it could come after the goodbye that forgets it.
    tickets.adopt(accountId, session.httpTicket)

    return inbox.onSessionChange(accountId) {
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
