package net.bestia.zone.cluster.relay

import org.springframework.stereotype.Component
import java.util.concurrent.ConcurrentHashMap

/** The accounts connected to this node that play on another one, each with that sim node. */
@Component
class GatewayRoutes {

  private val simNodeOf = ConcurrentHashMap<Long, Int>()
  private val dropped = ConcurrentHashMap.newKeySet<Long>()

  fun route(accountId: Long, simNodeId: Int) {
    simNodeOf[accountId] = simNodeId
  }

  fun simNodeOf(accountId: Long): Int? {
    return simNodeOf[accountId]
  }

  fun forget(accountId: Long): Int? {
    return simNodeOf.remove(accountId)
  }

  /**
   * Ends a route from this side, before the socket is closed. The socket's own goodbye then finds [wasDropped]
   * and reports nothing more.
   */
  fun drop(accountId: Long): Int? {
    dropped += accountId
    return simNodeOf.remove(accountId)
  }

  fun wasDropped(accountId: Long): Boolean {
    return dropped.remove(accountId)
  }

  fun accountsOn(simNodeId: Int): List<Long> {
    return simNodeOf.filterValues { it == simNodeId }.keys.toList()
  }
}
