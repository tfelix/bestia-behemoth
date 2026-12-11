package net.bestia.zone.cluster.relay

import net.bestia.zone.cluster.link.LinkPeer
import org.springframework.stereotype.Component
import java.util.concurrent.ConcurrentHashMap

/**
 * The accounts that play on this node while their connection is on another one, each with that gateway node.
 * Built from what the gateways report, so it needs no lookup anywhere and is read on the tick.
 */
@Component
class RemoteSessions {

  private val gatewayOf = ConcurrentHashMap<Long, LinkPeer>()

  val isEmpty: Boolean
    get() {
      return gatewayOf.isEmpty()
    }

  fun connected(accountId: Long, gateway: LinkPeer) {
    gatewayOf[accountId] = gateway
  }

  /** @return false when [accountId] is not connected through [gateway]: the report is stale */
  fun disconnected(accountId: Long, gateway: LinkPeer): Boolean {
    return gatewayOf.remove(accountId, gateway)
  }

  fun gatewayOf(accountId: Long): LinkPeer? {
    return gatewayOf[accountId]
  }

  fun isFrom(accountId: Long, gateway: LinkPeer): Boolean {
    return gatewayOf[accountId] == gateway
  }

  fun accountIds(): Set<Long> {
    return gatewayOf.keys.toSet()
  }

  fun accountsOf(gatewayNodeId: Int): List<Long> {
    return gatewayOf.filterValues { it.nodeId == gatewayNodeId }.keys.toList()
  }
}
