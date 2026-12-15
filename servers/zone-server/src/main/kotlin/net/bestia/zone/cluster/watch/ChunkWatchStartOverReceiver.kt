package net.bestia.zone.cluster.watch

import net.bestia.zone.cluster.link.LinkPeer
import net.bestia.zone.cluster.link.LinkReceiver
import net.bestia.zone.cluster.link.LinkTopic
import net.bestia.zone.ecs.core.World
import org.springframework.stereotype.Component

/** The owner's side of the link: a node that tells its watches anew. */
@Component
class ChunkWatchStartOverReceiver(
  private val watchers: RemoteWatchers,
  private val world: World,
) : LinkReceiver {

  override val topic = LinkTopic.CHUNK_WATCH_START_OVER

  override fun receive(from: LinkPeer, payload: ByteArray) {
    world.post { watchers.startOver(from.nodeId) }
  }
}
