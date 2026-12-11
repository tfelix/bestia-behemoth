package net.bestia.zone.cluster

import net.bestia.zone.cluster.link.LinkConfig
import org.springframework.boot.context.properties.ConfigurationProperties
import java.time.Duration

/**
 * @property nodeRegistration off only where several zones of one node id share a database on purpose: the tests.
 * @property simulatesWorld false for a node that owns no ground: it serves connections and simulates nothing.
 *   Stands in until cells are handed out between nodes.
 * @property publicEndpoint `host:port` a game client reaches this node's socket at.
 * @property holdTime how long a client whose sim node is away is kept waiting before its connection is closed.
 * @property heartbeatInterval how often the node says it is alive.
 * @property takeoverObservation how long a starting node watches a row a crash left behind, before it takes
 *   the node id. Several heartbeats long, so a live node is sure to be seen.
 * @property leaseLength how long a lease lasts in the database after its last renewal. A crashed node's jobs
 *   rest this long before another node takes them.
 * @property leaseTrusted how long the holder itself trusts a renewal. Shorter than [leaseLength], so a holder
 *   that cannot reach the database stops before another node may start.
 * @property bootLockWait how long a starting node waits for another node to finish its boot.
 */
@ConfigurationProperties(prefix = "zone.cluster")
data class ClusterConfig(
  val nodeRegistration: Boolean = true,
  val simulatesWorld: Boolean = true,
  val publicEndpoint: String = "localhost:8090",
  val holdTime: Duration = Duration.ofMinutes(3),
  val heartbeatInterval: Duration = Duration.ofSeconds(2),
  val takeoverObservation: Duration = Duration.ofSeconds(6),
  val leaseLength: Duration = Duration.ofSeconds(20),
  val leaseTrusted: Duration = Duration.ofSeconds(12),
  val bootLockWait: Duration = Duration.ofMinutes(10),
  val link: LinkConfig = LinkConfig(),
) {
  init {
    require(leaseTrusted < leaseLength) { "leaseTrusted $leaseTrusted must be shorter than leaseLength $leaseLength" }
    require(leaseTrusted >= heartbeatInterval.multipliedBy(3)) {
      "leaseTrusted $leaseTrusted must span three heartbeats of $heartbeatInterval, or one slow renewal drops a lease"
    }
    require(takeoverObservation >= heartbeatInterval.multipliedBy(2)) {
      "takeoverObservation $takeoverObservation must span at least two heartbeats of $heartbeatInterval, " +
        "or a live node with this id can be missed"
    }
  }
}
