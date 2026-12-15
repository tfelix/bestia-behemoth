package net.bestia.zone.cluster.relay

import net.bestia.zone.cluster.CellTable
import net.bestia.zone.cluster.link.LinkSelf
import net.bestia.zone.cluster.link.NodeLink
import org.springframework.stereotype.Component

/**
 * Says on which node an account that just connected plays. A node that owns cells takes its own connections.
 * Any other hands them to one node that does, the same for all gateways, so that node alone decides who holds
 * an account.
 */
@Component
class SimNodes(
  private val cells: CellTable,
  private val self: LinkSelf,
  private val link: NodeLink,
) {

  /** @return null when no node that owns cells can be reached */
  fun forNewSession(): Int? {
    val owners = cells.owners()
    if (self.nodeId in owners) return self.nodeId

    val reachable = link.connectedPeers().mapTo(HashSet()) { it.nodeId }

    return owners.filter { it in reachable }.minOrNull()
  }
}
