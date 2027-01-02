package net.bestia.zone.cluster

import io.github.oshai.kotlinlogging.KotlinLogging
import net.bestia.zone.config.ZoneConfig
import org.springframework.stereotype.Component
import java.time.Duration

/**
 * Claims this process's node id among the zone nodes and keeps the claim alive.
 *
 * A node that crashed leaves a row that looks alive. The next start watches it for a while: a heartbeat that
 * still counts up belongs to a live node, one that stands still to the dead one, and then the id is taken
 * with the next incarnation number.
 */
@Component
class NodeRegistration(
  private val store: ClusterNodeStore,
  private val zone: ZoneConfig,
  private val config: ClusterConfig,
  private val pause: (Duration) -> Unit = { Thread.sleep(it.toMillis()) },
  private val firstLook: FirstLookAtNode? = null,
  private val nanoTime: () -> Long = System::nanoTime,
) {

  @Volatile
  private var claimedIncarnation = 0L

  @Volatile
  private var superseded = false

  /** Which start of this node id this process is; a later start has a higher one. 0 before [claim]. */
  val incarnation: Long
    get() {
      return claimedIncarnation
    }

  /** True once a heartbeat found the row taken by a later start of this node id. */
  val isSuperseded: Boolean
    get() {
      return superseded
    }

  private val nodeId: Int
    get() {
      return zone.shardId
    }

  private val endpoints: NodeCard
    get() {
      return NodeCard(config.publicEndpoint, config.link.endpoint.ifBlank { null }, config.simulatesWorld)
    }

  /** @throws NodeIdInUseException when a live node holds this id */
  fun claim() {
    val seen = store.find(nodeId)
    if (seen == null) {
      if (!store.insert(nodeId, endpoints)) throw NodeIdInUseException(nodeId)
      claimedIncarnation = FIRST_INCARNATION
      LOG.info { "Zone node $nodeId registered" }
      return
    }

    if (!seen.stopped) watchForLife(seen)
    if (!store.takeOver(seen, endpoints)) throw NodeIdInUseException(nodeId)

    claimedIncarnation = seen.incarnation + 1
    LOG.info { "Zone node $nodeId registered, start number $incarnation" }
  }

  private fun watchForLife(seen: ClusterNodeStore.NodeRow) {
    val remaining = config.takeoverObservation - stoodStillFor(seen)
    if (remaining <= Duration.ZERO) {
      LOG.info { "Zone node $nodeId is still registered, but its heartbeat stood still during this boot" }
      return
    }

    LOG.info { "Zone node $nodeId is still registered. Watching for $remaining whether it is alive." }
    pause(remaining)

    if (store.find(nodeId) != seen) throw NodeIdInUseException(nodeId)
  }

  /** Zero when the row changed since the first look: then the watch starts anew. */
  private fun stoodStillFor(seen: ClusterNodeStore.NodeRow): Duration {
    val first = firstLook?.sighting
    if (first == null || first.row != seen) return Duration.ZERO

    return Duration.ofNanos(nanoTime() - first.atNanos)
  }

  fun heartbeat() {
    if (isSuperseded || store.beat(nodeId, incarnation)) return

    superseded = true
    LOG.error { "Zone node $nodeId was started again elsewhere; this process no longer owns the id" }
  }

  fun release() {
    if (incarnation == 0L || isSuperseded) return

    store.markStopped(nodeId, incarnation)
  }

  private companion object {
    private val LOG = KotlinLogging.logger { }

    const val FIRST_INCARNATION = 1L
  }
}
