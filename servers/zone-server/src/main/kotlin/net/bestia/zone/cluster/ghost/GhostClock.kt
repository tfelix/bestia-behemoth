package net.bestia.zone.cluster.ghost

import net.bestia.zone.cluster.link.LinkStream
import net.bestia.zone.cluster.link.LinkWatcher
import net.bestia.zone.config.SchedulingConfig
import net.bestia.zone.ecs.core.World
import org.springframework.scheduling.annotation.Scheduled
import org.springframework.stereotype.Component

/** Gives the ghosts their rhythm: both sides work between two ticks, a few times a second. */
@Component
class GhostClock(
  private val feed: GhostFeed,
  private val mirror: GhostMirror,
  private val dues: GhostDues,
  private val anchors: AnchorFeed,
  private val world: World,
) : LinkWatcher {

  @Scheduled(fixedDelay = ROUND_MILLIS, scheduler = SchedulingConfig.CLUSTER_CLOCKS)
  fun round() {
    world.post {
      feed.send(this)
      mirror.dropTheSilent(this)
      dues.carry(this)
      anchors.send(this)
      anchors.dropTheSilent()
    }
  }

  override fun peerLost(nodeId: Int, stream: LinkStream) {
    if (stream != LinkStream.REPLICATION) return

    world.post {
      mirror.dropAllOf(this, nodeId)
      anchors.forgetNode(nodeId)
    }
  }

  private companion object {
    /** How old a neighbour's picture of a border entity may be. An attack range is judged against it. */
    const val ROUND_MILLIS = 100L
  }
}
