package net.bestia.zone.cluster.link

import java.util.concurrent.ConcurrentHashMap

/** The nodes of one process that can reach each other: several zone contexts in a test, or just one node. */
class InMemoryLinkHub {

  private val nodes = ConcurrentHashMap<Int, InMemoryNodeLink>()

  fun join(nodeId: Int, link: InMemoryNodeLink) {
    val taken = nodes.putIfAbsent(nodeId, link)
    check(taken == null) { "Node $nodeId is on this hub already" }
  }

  fun leave(nodeId: Int, link: InMemoryNodeLink) {
    if (!nodes.remove(nodeId, link)) return

    nodes.values.forEach { it.lost(nodeId) }
  }

  fun find(nodeId: Int): InMemoryNodeLink? {
    return nodes[nodeId]
  }

  fun all(): Collection<InMemoryNodeLink> {
    return nodes.values
  }
}
