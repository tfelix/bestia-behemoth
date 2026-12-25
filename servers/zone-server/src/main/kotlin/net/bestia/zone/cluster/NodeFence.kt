package net.bestia.zone.cluster

import io.github.oshai.kotlinlogging.KotlinLogging
import io.micrometer.core.instrument.MeterRegistry
import net.bestia.zone.persistence.AsyncJobExecutor
import net.bestia.zone.persistence.WriteFence
import org.springframework.stereotype.Component
import java.time.Duration
import java.util.concurrent.CopyOnWriteArrayList

/**
 * The self-fence of this node. The heartbeat row is the proof that the node id is still ours. When the proof is
 * older than [ClusterConfig.fenceAfter] the node stops writing, before a new start of the id may take it over. The
 * world runs on until [ClusterConfig.standStillAfter]. When the row was taken, the node is lost for good.
 *
 * The age is judged at each read, not by the heartbeat thread: that thread may be the one that hangs.
 */
@Component
class NodeFence(
  private val config: ClusterConfig,
  jobs: AsyncJobExecutor,
  meters: MeterRegistry,
  private val now: () -> Long = System::nanoTime,
) : WriteFence {

  @Volatile
  private var lastProofNanos = now()

  @Volatile
  private var lost = false

  private val whenLost = CopyOnWriteArrayList<() -> Unit>()

  init {
    jobs.guardWith(this)
    meters.gauge("zone.node.fence", this) { it.state().ordinal.toDouble() }
  }

  override fun state(): WriteFence.State {
    if (lost) {
      return WriteFence.State.LOST
    }
    if (isProofOlderThan(config.fenceAfter)) {
      return WriteFence.State.PAUSED
    }

    return WriteFence.State.OPEN
  }

  override fun haltsWorld(): Boolean {
    return lost || isProofOlderThan(config.standStillAfter)
  }

  private fun isProofOlderThan(age: Duration): Boolean {
    return config.nodeRegistration && now() - lastProofNanos > age.toNanos()
  }

  fun proofRenewed() {
    val wasPaused = state() == WriteFence.State.PAUSED
    lastProofNanos = now()

    if (wasPaused) {
      LOG.warn { "This node's heartbeat is written again; its writes go on" }
    }
  }

  fun lose() {
    if (lost) {
      return
    }

    lost = true
    LOG.error { "This node lost its id to another start. The tick and all writes stop for good." }
    whenLost.forEach { it() }
  }

  fun onLost(action: () -> Unit) {
    whenLost += action
  }

  private companion object {
    private val LOG = KotlinLogging.logger { }
  }
}
