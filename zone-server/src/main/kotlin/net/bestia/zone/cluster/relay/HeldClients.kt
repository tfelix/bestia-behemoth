package net.bestia.zone.cluster.relay

import io.github.oshai.kotlinlogging.KotlinLogging
import io.micrometer.core.instrument.Counter
import io.micrometer.core.instrument.MeterRegistry
import net.bestia.zone.cluster.ClusterConfig
import net.bestia.zone.message.ClientSockets
import org.springframework.scheduling.annotation.Scheduled
import org.springframework.stereotype.Component
import java.util.concurrent.ConcurrentHashMap

/**
 * The clients connected here whose sim node is away. Their sockets stay open and they are told to wait, so a
 * node that restarts does not throw its players back to the menu.
 */
@Component
class HeldClients(
  private val routes: GatewayRoutes,
  private val simNodes: SimNodes,
  private val sockets: ClientSockets,
  private val config: ClusterConfig,
  meters: MeterRegistry,
) {

  private class Hold(val simNodeId: Int, val sinceNanos: Long)

  private val holds = ConcurrentHashMap<Long, Hold>()
  private val givenUp: Counter = meters.counter("zone.relay.holds.ended", "outcome", "given_up")
  private val sentBack: Counter = meters.counter("zone.relay.holds.ended", "outcome", "reconnect")

  init {
    meters.gauge("zone.relay.held", holds) { it.size.toDouble() }
  }

  fun hold(accountId: Long, simNodeId: Int) {
    routes.forget(accountId)
    if (holds.putIfAbsent(accountId, Hold(simNodeId, System.nanoTime())) == null) {
      sockets.sendMessage(accountId, WorldHoldSMSG(held = true))
    }
  }

  fun isHeld(accountId: Long): Boolean {
    return holds.containsKey(accountId)
  }

  /** @return the sim node the account played on, when it was held */
  fun forget(accountId: Long): Int? {
    return holds.remove(accountId)?.simNodeId
  }

  @Scheduled(fixedDelay = CHECK_MILLIS)
  fun endHolds() {
    if (holds.isEmpty()) {
      return
    }

    // The node kept no session over its restart, so the client comes in anew. It does that by itself.
    val simIsBack = simNodes.forNewSession() != null
    val oldest = System.nanoTime() - config.holdTime.toNanos()

    for ((accountId, hold) in holds) {
      if (simIsBack) {
        end(accountId, RECONNECT, sentBack)
      } else if (hold.sinceNanos < oldest) {
        end(accountId, RelayingClientInbound.UNREACHABLE, givenUp)
      }
    }
  }

  private fun end(accountId: Long, reason: String, outcome: Counter) {
    if (holds.remove(accountId) == null) {
      return
    }

    LOG.info { "Hold of account $accountId ends: $reason" }
    outcome.increment()
    routes.drop(accountId)
    sockets.disconnect(accountId, reason)
  }

  companion object {
    private val LOG = KotlinLogging.logger { }

    /** The client opens a new connection at once and enters the world again. */
    const val RECONNECT = "RECONNECT"
    private const val CHECK_MILLIS = 1_000L
  }
}
