package net.bestia.zone.cluster.link

import net.bestia.zone.cluster.ClusterNodeStore
import net.bestia.zone.cluster.RunningNodes
import org.springframework.beans.factory.ObjectProvider
import org.springframework.stereotype.Component

/** Tells this node which nodes run, and the link whom to connect to. Called with the heartbeat, so off the tick: it reads the database. */
@Component
class LinkPeerWatch(
  private val store: ClusterNodeStore,
  private val link: ObjectProvider<NettyNodeLink>,
  private val nodes: RunningNodes,
) {

  fun look() {
    val running = store.running()

    nodes.update(running)
    link.ifAvailable?.meet(running)
  }
}
