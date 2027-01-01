package net.bestia.zone.cluster.relay

import io.github.oshai.kotlinlogging.KotlinLogging
import io.micrometer.core.instrument.Counter
import io.micrometer.core.instrument.MeterRegistry
import net.bestia.account.Authority
import net.bestia.zone.cluster.ClusterConfig
import net.bestia.zone.cluster.link.LinkTopic
import net.bestia.zone.cluster.link.NodeLink
import net.bestia.zone.config.SchedulingConfig
import net.bestia.zone.session.HttpTicketService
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
  private val link: NodeLink,
  private val tickets: HttpTicketService,
  meters: MeterRegistry,
) {

  private class Hold(val simNodeId: Int, val authorities: Set<Authority>, val sinceNanos: Long)

  private val holds = ConcurrentHashMap<Long, Hold>()
  private val givenUp: Counter = meters.counter("zone.relay.holds.ended", "outcome", "given_up")
  private val resumed: Counter = meters.counter("zone.relay.holds.ended", "outcome", "resumed")

  init {
    meters.gauge("zone.relay.held", holds) { it.size.toDouble() }
  }

  fun hold(accountId: Long, simNodeId: Int) {
    val authorities = routes.authoritiesOf(accountId)
    routes.forget(accountId)
    if (holds.putIfAbsent(accountId, Hold(simNodeId, authorities, System.nanoTime())) == null) {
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

  @Scheduled(fixedDelay = CHECK_MILLIS, scheduler = SchedulingConfig.CLUSTER_CLOCKS)
  fun endHolds() {
    endHolds(nowNanos = System.nanoTime())
  }

  internal fun endHolds(nowNanos: Long) {
    if (holds.isEmpty()) {
      return
    }

    val simNode = simNodes.forNewSession()
    val oldest = nowNanos - config.holdTime.toNanos()

    for ((accountId, hold) in holds) {
      if (simNode != null) {
        resume(accountId, hold, simNode)
      } else if (hold.sinceNanos < oldest) {
        giveUp(accountId)
      }
    }
  }

  /**
   * Reports the connection to the sim node again, as when the client connected. The node kept no session over
   * its restart, so the client then enters the world anew, on the socket it has.
   */
  private fun resume(accountId: Long, hold: Hold, simNode: Int) {
    // Routed before the report leaves: the sim node may answer the client before `send` returns.
    routes.route(accountId, simNode, hold.authorities)
    val report = RelayMessage.Connected(accountId, hold.authorities, tickets.ticketFor(accountId))
    if (!link.send(simNode, LinkTopic.CLIENT_CONNECTED, RelayCodec.encode(report))) {
      // Still held; the next round tries again.
      routes.forget(accountId)
      return
    }

    if (holds.remove(accountId, hold)) {
      LOG.info { "Hold of account $accountId ends: it plays on node $simNode again" }
      resumed.increment()
      sockets.sendMessage(accountId, WorldHoldSMSG(held = false))
    }
  }

  private fun giveUp(accountId: Long) {
    if (holds.remove(accountId) == null) {
      return
    }

    LOG.info { "Hold of account $accountId ends: no node simulates the world" }
    givenUp.increment()
    routes.drop(accountId)
    sockets.disconnect(accountId, RelayingClientInbound.UNREACHABLE)
  }

  companion object {
    private val LOG = KotlinLogging.logger { }
    private const val CHECK_MILLIS = 1_000L
  }
}
