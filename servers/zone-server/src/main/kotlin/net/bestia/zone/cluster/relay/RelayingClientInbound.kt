package net.bestia.zone.cluster.relay

import io.github.oshai.kotlinlogging.KotlinLogging
import net.bestia.account.Authority
import net.bestia.protocol.EnvelopeProto.Envelope
import net.bestia.zone.cluster.link.LinkSelf
import net.bestia.zone.cluster.link.LinkTopic
import net.bestia.zone.cluster.link.NodeLink
import net.bestia.zone.config.SchedulingConfig
import net.bestia.zone.message.ClientSockets
import net.bestia.zone.session.ClientInbound
import net.bestia.zone.session.HttpTicketService
import net.bestia.zone.session.LocalClientInbound
import net.bestia.zone.util.AccountId
import org.springframework.context.annotation.Primary
import org.springframework.scheduling.annotation.Scheduled
import org.springframework.stereotype.Component
import java.util.concurrent.ConcurrentHashMap

/**
 * The gateway role. What a client connection does goes to the node the account plays on: into this node's own
 * game, or over the link. The socket does not learn which.
 */
@Component
@Primary
class RelayingClientInbound(
  private val local: LocalClientInbound,
  private val simNodes: SimNodes,
  private val self: LinkSelf,
  private val routes: GatewayRoutes,
  private val remote: RemoteSessions,
  private val link: NodeLink,
  private val sockets: ClientSockets,
  private val tickets: HttpTicketService,
  private val held: HeldClients,
  private val moving: MovingSessions,
) : ClientInbound {

  /** Disconnects a sim node was not told yet, as `simNodeId to accountId`. It would keep the player in its world. */
  private val owed = ConcurrentHashMap.newKeySet<Pair<Int, AccountId>>()

  override fun connected(accountId: AccountId, authorities: Set<Authority>) {
    // Left over when this node closed a connection that was gone already.
    routes.wasDropped(accountId)
    held.forget(accountId)

    val simNode = simNodes.forNewSession()

    if (simNode == self.nodeId) {
      endRemoteSession(accountId)
      local.connected(accountId, authorities)
      return
    }

    if (simNode == null) {
      LOG.warn { "No node that simulates the world is reachable; refusing account $accountId" }
      refuse(accountId)
      return
    }

    // Routed before the report leaves: the sim node may answer the client before `send` returns.
    routes.route(accountId, simNode, authorities)
    val report = RelayMessage.Connected(accountId, authorities, tickets.ticketFor(accountId))
    if (!link.send(simNode, LinkTopic.CLIENT_CONNECTED, RelayCodec.encode(report))) {
      refuse(accountId)
    }
  }

  /** The account logs in here while it still plays through another node's socket: this login wins, as on one node. */
  private fun endRemoteSession(accountId: AccountId) {
    val gateway = remote.gatewayOf(accountId) ?: return

    link.send(gateway.nodeId, LinkTopic.CLIENT_CLOSE, RelayCodec.encode(RelayMessage.Close(accountId, OTHER_CONNECTION)))
    if (remote.disconnected(accountId, gateway)) local.disconnected(accountId)
  }

  override fun received(accountId: AccountId, envelope: Envelope) {
    // Nothing takes input while the world stands still for this client.
    if (held.isHeld(accountId)) {
      return
    }

    val simNode = routes.simNodeOf(accountId)
    if (simNode == null) {
      if (moving.isOnTheMove(accountId) && moving.take(accountId, envelope.toByteArray())) return

      local.received(accountId, envelope)
      return
    }

    val message = RelayMessage.FromClient(accountId, envelope.toByteArray())
    if (!link.send(simNode, LinkTopic.CLIENT_IN, RelayCodec.encode(message))) {
      // A message lost in the middle leaves the client out of step, so its session there must end.
      LOG.warn { "Node $simNode did not take a message of account $accountId; holding its connection" }
      owed += simNode to accountId
      held.hold(accountId, simNode)
    }
  }

  override fun disconnected(accountId: AccountId) {
    if (routes.wasDropped(accountId)) return

    val simNode = routes.forget(accountId) ?: held.forget(accountId)
    if (simNode == null) {
      // A socket this node closed because the account now plays through another node must not end that session.
      if (remote.gatewayOf(accountId) == null) local.disconnected(accountId)
      return
    }

    tickets.forget(accountId)
    if (!tell(simNode, accountId)) owed += simNode to accountId
  }

  private fun refuse(accountId: AccountId) {
    routes.drop(accountId)
    tickets.forget(accountId)
    sockets.disconnect(accountId, UNREACHABLE)
  }

  private fun tell(simNode: Int, accountId: AccountId): Boolean {
    return link.send(simNode, LinkTopic.CLIENT_DISCONNECTED, RelayCodec.encode(RelayMessage.Disconnected(accountId)))
  }

  @Scheduled(fixedDelay = OWED_RETRY_MILLIS, scheduler = SchedulingConfig.CLUSTER_CLOCKS)
  fun tellOwedDisconnects() {
    for (entry in owed) {
      val (simNode, accountId) = entry
      // An account that came back meanwhile is connected there again; the old goodbye would end the new session.
      if (routes.simNodeOf(accountId) == simNode || tell(simNode, accountId)) owed -= entry
    }
  }

  companion object {
    private val LOG = KotlinLogging.logger { }

    const val OTHER_CONNECTION = "OTHER_CONNECTION"

    /** The client is told to come back later; it may then reach a node that is up. */
    const val UNREACHABLE = "SERVER_NOT_READY"
    private const val OWED_RETRY_MILLIS = 2_000L
  }
}
