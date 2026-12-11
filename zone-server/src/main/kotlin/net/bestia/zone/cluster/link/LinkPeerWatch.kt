package net.bestia.zone.cluster.link

import net.bestia.zone.cluster.ClusterNodeStore
import org.springframework.beans.factory.ObjectProvider
import org.springframework.stereotype.Component

/** Tells the link which nodes run. Called with the heartbeat, so off the tick: it reads the database. */
@Component
class LinkPeerWatch(
  private val store: ClusterNodeStore,
  private val link: ObjectProvider<NettyNodeLink>,
) {

  fun look() {
    val netty = link.ifAvailable ?: return

    netty.meet(store.running())
  }
}
