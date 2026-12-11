package net.bestia.zone.cluster.relay

import net.bestia.zone.cluster.ClusterConfig
import net.bestia.zone.cluster.RunningNodes
import net.bestia.zone.cluster.link.LinkSelf
import net.bestia.zone.cluster.link.NodeLink
import org.springframework.stereotype.Component

/**
 * Says on which node an account that just connected plays. A node that simulates the world takes its own
 * connections. Any other hands them to one node that does, the same for all gateways, so that node alone decides
 * who holds an account.
 */
@Component
class SimNodes(
  private val config: ClusterConfig,
  private val self: LinkSelf,
  private val running: RunningNodes,
  private val link: NodeLink,
) {

  /** @return null when no node that simulates the world can be reached */
  fun forNewSession(): Int? {
    if (config.simulatesWorld) return self.nodeId

    val reachable = link.connectedPeers().mapTo(HashSet()) { it.nodeId }

    return running.all().filter { it.simulatesWorld && it.nodeId in reachable }.minOfOrNull { it.nodeId }
  }
}
