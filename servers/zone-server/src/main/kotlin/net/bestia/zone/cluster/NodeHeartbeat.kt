package net.bestia.zone.cluster

import net.bestia.zone.cluster.move.CellAdoption
import org.springframework.beans.factory.ObjectProvider
import io.github.oshai.kotlinlogging.KotlinLogging
import net.bestia.zone.cluster.link.LinkPeerWatch
import org.springframework.context.SmartLifecycle
import org.springframework.stereotype.Component
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledExecutorService
import java.util.concurrent.TimeUnit

/**
 * Claims the node id before anything else starts, and gives it back after everything else stopped: the world
 * is saved under this node's id, so the id must outlive the save.
 */
@Component
class NodeHeartbeat(
  private val registration: NodeRegistration,
  private val leases: SingletonLeases,
  private val peers: LinkPeerWatch,
  private val config: ClusterConfig,
  private val fence: NodeFence,
  private val cells: CellTable,
  private val adoption: ObjectProvider<CellAdoption>,
) : SmartLifecycle {

  private var timer: ScheduledExecutorService? = null

  override fun start() {
    if (!config.nodeRegistration) return

    registration.claim()
    fence.proofRenewed()
    // At once, so a node knows its peers before it takes its first connection.
    lookForPeers()

    val interval = config.heartbeatInterval.toMillis()
    // One thread for each of the two: what the node looks up shares its connections with the whole zone, and a wait
    // for one must not hold up the heartbeat.
    timer = Executors.newScheduledThreadPool(2) { Thread(it, "zone-node-heartbeat").apply { isDaemon = true } }
      .also {
        it.scheduleAtFixedRate(::beat, interval, interval, TimeUnit.MILLISECONDS)
        it.scheduleAtFixedRate(::lookAround, interval, interval, TimeUnit.MILLISECONDS)
      }
  }

  /** A database that is away for a moment must not end the timer: an exception would cancel every later beat. */
  private fun beat() {
    try {
      registration.heartbeat()
      if (registration.isSuperseded) fence.lose() else fence.proofRenewed()
    } catch (e: Exception) {
      LOG.warn(e) { "Could not write this node's heartbeat" }
    }
  }

  private fun lookAround() {
    try {
      leases.renewAll()
    } catch (e: Exception) {
      LOG.warn(e) { "Could not renew this node's leases" }
    }
    lookForPeers()
    try {
      cells.refresh()
      // Cells a node gave to this one while the call about it was lost.
      adoption.ifAvailable?.lookForGained()
    } catch (e: Exception) {
      LOG.warn(e) { "Could not read which node owns which cell" }
    }
  }

  private fun lookForPeers() {
    try {
      peers.look()
    } catch (e: Exception) {
      LOG.warn(e) { "Could not look for the other nodes" }
    }
  }

  override fun stop() {
    val running = timer ?: return
    timer = null

    running.shutdownNow()
    running.awaitTermination(STOP_SECONDS, TimeUnit.SECONDS)
    leases.giveUpAll()
    registration.release()
  }

  override fun isRunning(): Boolean {
    return timer != null
  }

  override fun getPhase(): Int {
    return Int.MIN_VALUE
  }

  private companion object {
    private val LOG = KotlinLogging.logger { }

    const val STOP_SECONDS = 5L
  }
}
