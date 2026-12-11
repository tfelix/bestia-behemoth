package net.bestia.zone.cluster.relay

import io.github.oshai.kotlinlogging.KotlinLogging
import net.bestia.zone.cluster.link.LinkStream
import net.bestia.zone.cluster.link.LinkWatcher
import net.bestia.zone.session.LocalClientInbound
import org.springframework.stereotype.Component

/**
 * Deals with what a lost peer leaves behind. A gateway that is gone can bring no goodbye for its players, so
 * their sessions end. The clients of a sim node that is gone are held until it is back.
 */
@Component
class RelayLoss(
  private val remote: RemoteSessions,
  private val routes: GatewayRoutes,
  private val local: LocalClientInbound,
  private val held: HeldClients,
) : LinkWatcher {

  override fun peerLost(nodeId: Int, stream: LinkStream) {
    if (stream != LinkStream.RELAY) return

    val players = remote.accountsOf(nodeId)
    for (accountId in players) {
      val gateway = remote.gatewayOf(accountId) ?: continue
      if (remote.disconnected(accountId, gateway)) local.disconnected(accountId)
    }

    val clients = routes.accountsOn(nodeId)
    for (accountId in clients) {
      held.hold(accountId, nodeId)
    }

    if (players.isNotEmpty() || clients.isNotEmpty()) {
      LOG.warn { "Node $nodeId is gone: ended ${players.size} sessions it was the gateway of, holding ${clients.size} connections it played for" }
    }
  }

  private companion object {
    private val LOG = KotlinLogging.logger { }
  }
}
