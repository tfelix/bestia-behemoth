package net.bestia.zone.cluster

import io.github.oshai.kotlinlogging.KotlinLogging
import net.bestia.zone.config.ZoneConfig
import net.bestia.zone.world.EndedWorldGate
import org.springframework.stereotype.Component
import java.time.Duration

/**
 * Waits at boot until the other nodes have left an ended world. Each of them reads the end from the database
 * within seconds and stops, so the wait is short. A node that started again since is not waited for: it stands
 * behind this one at the boot lock and loads the new world.
 */
@Component
class NodesOfTheEndedWorld(
  private val store: ClusterNodeStore,
  private val zone: ZoneConfig,
  private val config: ClusterConfig,
  private val pause: (Duration) -> Unit = { Thread.sleep(it.toMillis()) },
) : EndedWorldGate {

  override fun awaitNoNodeRunsTheEndedWorld() {
    if (!config.nodeRegistration) return

    var running = others()
    var waited = Duration.ZERO
    while (running.isNotEmpty()) {
      check(waited < MAX_WAIT) { "Zone nodes ${running.keys} still run the ended world after $waited" }
      LOG.info { "Waiting for zone nodes ${running.keys} to leave the ended world" }
      pause(config.takeoverObservation)
      waited += config.takeoverObservation

      // A row that did not count on belongs to a crashed node, which writes nothing.
      val before = running
      running = others().filter { (nodeId, row) -> before[nodeId].let { it != null && it.incarnation == row.incarnation && it.beat != row.beat } }
    }
  }

  private fun others(): Map<Int, ClusterNodeStore.NodeRow> {
    return store.running()
      .filter { it.nodeId != zone.shardId }
      .mapNotNull { store.find(it.nodeId) }
      .filter { !it.stopped }
      .associateBy { it.nodeId }
  }

  private companion object {
    val LOG = KotlinLogging.logger { }
    val MAX_WAIT: Duration = Duration.ofMinutes(5)
  }
}
