package net.bestia.zone.cluster

import net.bestia.zone.cluster.ClusterNodeStore.RunningNode
import org.springframework.stereotype.Component

/** The nodes of the cluster as the last heartbeat read them. Memory only, so the tick may ask. */
@Component
class RunningNodes {

  @Volatile
  private var seen: List<RunningNode> = emptyList()

  fun update(running: List<RunningNode>) {
    seen = running
  }

  fun all(): List<RunningNode> {
    return seen
  }
}
