package net.bestia.zone.cluster.move

import io.github.oshai.kotlinlogging.KotlinLogging
import net.bestia.zone.cluster.ClusterConfig
import net.bestia.zone.cluster.JobLeases
import org.springframework.scheduling.annotation.Scheduled
import org.springframework.stereotype.Component

/**
 * Moves ground from the busiest node to the idlest by itself, when [BalancerConfig.enabled] says so. One node
 * looks at all loads, under a lease: two nodes deciding would move ground both ways.
 */
@Component
class CellBalancer(
  private val loads: NodeLoads,
  private val moves: CellMove,
  private val leases: JobLeases,
  config: ClusterConfig,
) {

  private val config = config.balancer
  private val rule = BalanceRule(this.config)

  @Scheduled(fixedDelay = LOOK_MILLIS)
  fun look() {
    if (!config.enabled || !leases.holds(JobLeases.BALANCING)) return

    val move = rule.look(loads.all()) ?: return
    LOG.info { "Zone node ${move.from} is busier than node ${move.to}: it gives away up to ${(move.share * 100).toInt()} % of its load" }
    moves.requestShed(move.from, move.to, move.share).thenAccept { LOG.info { "Balancer: $it" } }
  }

  private companion object {
    val LOG = KotlinLogging.logger { }
    const val LOOK_MILLIS = 60_000L
  }
}
