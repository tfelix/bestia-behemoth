package net.bestia.zone.cluster.relay

import org.springframework.stereotype.Component
import java.util.concurrent.ConcurrentHashMap

/** The accounts connected to this node that play on another one, each with that sim node. */
@Component
class GatewayRoutes {

  private val simNodeOf = ConcurrentHashMap<Long, Int>()

  fun route(accountId: Long, simNodeId: Int) {
    simNodeOf[accountId] = simNodeId
  }

  fun simNodeOf(accountId: Long): Int? {
    return simNodeOf[accountId]
  }

  fun forget(accountId: Long): Int? {
    return simNodeOf.remove(accountId)
  }

  fun accountsOn(simNodeId: Int): List<Long> {
    return simNodeOf.filterValues { it == simNodeId }.keys.toList()
  }
}
