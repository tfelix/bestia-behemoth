package net.bestia.zone.cluster.handoff

import io.github.oshai.kotlinlogging.KotlinLogging
import net.bestia.zone.cluster.OwnedCells
import net.bestia.zone.cluster.ghost.GhostMirror
import net.bestia.zone.cluster.link.LinkPeer
import net.bestia.zone.cluster.link.LinkResponder
import net.bestia.zone.cluster.link.LinkSelf
import net.bestia.zone.cluster.link.LinkTopic
import net.bestia.zone.cluster.link.NodeLink
import net.bestia.zone.cluster.relay.GatewayRoutes
import net.bestia.zone.cluster.relay.MovingSessions
import net.bestia.zone.cluster.relay.RelayCodec
import net.bestia.zone.cluster.relay.RelayMessage
import net.bestia.zone.cluster.relay.RemoteSessions
import net.bestia.zone.cluster.watch.RemoteWatchers
import net.bestia.zone.ecs.codec.EntityCodec
import net.bestia.zone.ecs.core.World
import net.bestia.zone.identity.ecs.Account
import net.bestia.zone.identity.ecs.OwnedBestia
import net.bestia.zone.movement.ecs.Position
import net.bestia.zone.persistence.EntityEpoch
import net.bestia.zone.session.ConnectionInfoService
import net.bestia.zone.util.EntityId
import net.bestia.zone.world.stream.ChunkEntityVisibility
import net.bestia.zone.world.stream.ChunkSubscriptionService
import org.springframework.stereotype.Component
import java.util.concurrent.CompletableFuture

/** The receiving side of a handoff: takes entities that walked onto this node's ground. */
@Component
class HandoffArrivals(
  private val world: World,
  private val owned: OwnedCells,
  private val codec: EntityCodec,
  private val mirror: GhostMirror,
  private val standing: ChunkEntityVisibility,
  private val subscriptions: ChunkSubscriptionService,
  private val played: PlayedSessions,
  private val sessions: ConnectionInfoService,
  private val self: LinkSelf,
  private val link: NodeLink,
  private val routes: GatewayRoutes,
  private val remote: RemoteSessions,
  private val watchers: RemoteWatchers,
  private val moving: MovingSessions,
) : LinkResponder {

  override val topic = LinkTopic.HANDOFF

  override fun answer(from: LinkPeer, payload: ByteArray): CompletableFuture<ByteArray> {
    val offer = HandoffOffer.decode(payload)
    val answer = CompletableFuture<ByteArray>()

    world.post {
      try {
        take(this, offer, from.nodeId).whenComplete { taken, failure ->
          if (failure == null) answer.complete(taken.encode()) else answer.completeExceptionally(failure)
        }
      } catch (e: RuntimeException) {
        LOG.error(e) { "Could not take entity ${offer.travellers.first().image.id} from node ${from.nodeId}" }
        answer.completeExceptionally(e)
      }
    }

    return answer
  }

  /** On the tick. Asked twice it answers the same: the sender asks again when the first answer got lost. */
  fun take(world: World, offer: HandoffOffer, fromNodeId: Int): CompletableFuture<HandoffAnswer> {
    if (!owned.ownsColumn(offer.chunkX, offer.chunkY)) return CompletableFuture.completedFuture(HandoffAnswer.Refused)

    val session = offer.session
    // Before its entities stand here: what they cause is sent to the client from the first moment.
    if (session != null && !reaches(session, fromNodeId)) return CompletableFuture.completedFuture(HandoffAnswer.Refused)

    offer.travellers.forEach { create(world, it) }
    val taken = HandoffAnswer.Taken(offer.travellers.associate { it.image.id to unseenOf(world, it) })
    if (session == null) {
      offer.travellers.forEach { joinItsOwner(world, it.image.id) }
      return CompletableFuture.completedFuture(taken)
    }

    return played.settle(world, session).thenApply {
      tellGateway(session)
      taken
    }
  }

  /** @return false when the node that holds the client's connection cannot be reached from here */
  private fun reaches(session: SessionImage, fromNodeId: Int): Boolean {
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

  private fun create(world: World, traveller: Traveller) {
    val id = traveller.image.id
    if (world.isAlive(id) && !world.isGhost(id)) return

    // Its ghost stood here until now. The entity itself takes its place.
    mirror.drop(world, id)
    codec.decode(world, traveller.image)
    // So a write of the old node that is still on its way does not land over this node's writes.
    EntityEpoch.raise(world, id)
  }

  /** A bestia that follows its master over the border later is a part of the session it finds here. */
  private fun joinItsOwner(world: World, id: EntityId) {
    val bestia = world.get(id, OwnedBestia::class) ?: return
    val accountId = world.get(id, Account::class)?.accountId ?: return
    if (!sessions.isPlaying(accountId, bestia.masterId)) return

    sessions.registerPlayerBestiaEntity(accountId, bestia.masterId, bestia.playerBestiaId, id)
  }

  private fun tellGateway(session: SessionImage) {
    if (session.gatewayNodeId == self.nodeId) return

    val moved = RelayMessage.Connected(session.accountId, session.authorities, session.httpTicket)
    link.send(session.gatewayNodeId, LinkTopic.CLIENT_MOVED, RelayCodec.encode(moved))
  }

  private fun unseenOf(world: World, traveller: Traveller): LongArray {
    val at = world.get(traveller.image.id, Position::class)?.toVec3L() ?: return traveller.viewers
    val seeing = subscriptions.subscribersOf(standing.chunkAt(at))

    return traveller.viewers.filterNot { it in seeing }.toLongArray()
  }

  private companion object {
    val LOG = KotlinLogging.logger { }
  }
}
