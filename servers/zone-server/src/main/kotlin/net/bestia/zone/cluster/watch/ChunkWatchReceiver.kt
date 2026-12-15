package net.bestia.zone.cluster.watch

import net.bestia.zone.cluster.link.LinkPeer
import net.bestia.zone.cluster.link.LinkReceiver
import net.bestia.zone.cluster.link.LinkStream
import net.bestia.zone.cluster.link.LinkTopic
import net.bestia.zone.cluster.link.LinkWatcher
import net.bestia.zone.ecs.core.World
import org.springframework.stereotype.Component

/** The owner's side of the link: takes the watches of other nodes onto the tick. */
@Component
class ChunkWatchReceiver(
  private val watchers: RemoteWatchers,
  private val world: World,
) : LinkReceiver, LinkWatcher {

  override val topic = LinkTopic.CHUNK_WATCH

  override fun receive(from: LinkPeer, payload: ByteArray) {
    val watch = ChunkWatch.decode(payload)

    world.post { watchers.apply(from.nodeId, watch) }
  }

  override fun peerLost(nodeId: Int, stream: LinkStream) {
    if (stream != LinkStream.REPLICATION) return

    world.post { watchers.forgetNode(nodeId) }
  }
}
