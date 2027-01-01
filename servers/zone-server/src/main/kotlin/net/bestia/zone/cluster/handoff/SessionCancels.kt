package net.bestia.zone.cluster.handoff

import net.bestia.zone.cluster.link.LinkPeer
import net.bestia.zone.cluster.link.LinkReceiver
import net.bestia.zone.cluster.link.LinkTopic
import net.bestia.zone.cluster.link.NodeLink
import net.bestia.zone.config.SchedulingConfig
import net.bestia.zone.ecs.core.World
import org.springframework.scheduling.annotation.Scheduled
import org.springframework.stereotype.Component
import java.nio.ByteBuffer
import java.util.concurrent.ConcurrentLinkedQueue

/**
 * Takes back a session a node may have taken without this node hearing of it: its answer got lost. Without
 * this the session would be played on both nodes.
 */
@Component
class SessionCancels(
  private val link: NodeLink,
  private val world: World,
  private val arrivals: SessionArrivals,
) : LinkReceiver {

  private class Owed(val nodeId: Int, val payload: ByteArray)

  private val owed = ConcurrentLinkedQueue<Owed>()

  override val topic = LinkTopic.SESSION_CANCEL

  fun send(nodeId: Int, accountId: Long, moveId: Long) {
    val payload = ByteBuffer.allocate(2 * Long.SIZE_BYTES).putLong(accountId).putLong(moveId).array()
    if (!link.send(nodeId, LinkTopic.SESSION_CANCEL, payload)) owed += Owed(nodeId, payload)
  }

  /** A node whose link is gone ends the sessions of this node's clients by itself. */
  @Scheduled(fixedDelay = RETRY_MILLIS, scheduler = SchedulingConfig.CLUSTER_CLOCKS)
  fun retry() {
    val connected = link.connectedPeers().mapTo(HashSet()) { it.nodeId }

    owed.removeIf { it.nodeId !in connected || link.send(it.nodeId, LinkTopic.SESSION_CANCEL, it.payload) }
  }

  override fun receive(from: LinkPeer, payload: ByteArray) {
    val buffer = ByteBuffer.wrap(payload)
    val accountId = buffer.long
    val moveId = buffer.long

    world.post { arrivals.cancel(this, accountId, moveId) }
  }

  private companion object {
    const val RETRY_MILLIS = 2_000L
  }
}
