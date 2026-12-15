package net.bestia.zone.cluster.link

import net.bestia.zone.cluster.NodeRegistration
import net.bestia.zone.config.ZoneConfig
import org.springframework.stereotype.Component

/** Who this node is to its peers. */
@Component
class LinkSelf(
  private val zone: ZoneConfig,
  private val registration: NodeRegistration,
) {

  val nodeId: Int
    get() {
      return zone.shardId
    }

  /** Read anew each time: the incarnation is known only once the node id is claimed. */
  fun peer(): LinkPeer {
    return LinkPeer(zone.shardId, registration.incarnation)
  }
}
