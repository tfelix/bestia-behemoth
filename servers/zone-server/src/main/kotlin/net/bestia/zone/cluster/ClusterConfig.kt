package net.bestia.zone.cluster

import net.bestia.zone.cluster.move.BalancerConfig
import net.bestia.zone.cluster.link.LinkConfig
import org.springframework.boot.context.properties.ConfigurationProperties
import java.time.Duration

/**
 * @property nodeRegistration off only where several zones of one node id share a database on purpose: the tests.
 * @property simulatesWorld false for a node that claims no cells at its boot: it serves connections only.
 * @property publicEndpoint `host:port` a game client reaches this node's socket at.
 * @property holdTime how long a client whose sim node is away is kept waiting before its connection is closed.
 * @property heartbeatInterval how often the node says it is alive.
 * @property takeoverObservation how long a starting node watches a row a crash left behind, before it takes
 *   the node id. Several heartbeats long, so a live node is sure to be seen.
 * @property fenceAfter how old this node's last written heartbeat may be before it stops its writes. Shorter than
 *   [takeoverObservation], so nothing is written any more when a new start may take its id.
 * @property standStillAfter how old that heartbeat may be before the tick stops too. Longer than [fenceAfter], so a
 *   database that hangs for a few seconds delays the saves and not the game.
 * @property exitWhenLost off only where several nodes share one JVM: the tests.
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
  val fenceAfter: Duration = Duration.ofSeconds(4),
  val standStillAfter: Duration = Duration.ofSeconds(10),
  val exitWhenLost: Boolean = true,
  val leaseLength: Duration = Duration.ofSeconds(20),
  val leaseTrusted: Duration = Duration.ofSeconds(12),
  val bootLockWait: Duration = Duration.ofMinutes(10),
  val link: LinkConfig = LinkConfig(),
  val balancer: BalancerConfig = BalancerConfig(),
) {
  init {
    require(leaseTrusted < leaseLength) { "leaseTrusted $leaseTrusted must be shorter than leaseLength $leaseLength" }
    require(leaseTrusted >= heartbeatInterval.multipliedBy(3)) {
      "leaseTrusted $leaseTrusted must span three heartbeats of $heartbeatInterval, or one slow renewal drops a lease"
    }
    require(fenceAfter < takeoverObservation) {
      "fenceAfter $fenceAfter must be shorter than takeoverObservation $takeoverObservation, " +
        "or a new start can take this node's id while it still writes"
    }
    require(standStillAfter >= fenceAfter) {
      "standStillAfter $standStillAfter must not be shorter than fenceAfter $fenceAfter"
    }
    require(fenceAfter >= heartbeatInterval.multipliedBy(2)) {
      "fenceAfter $fenceAfter must span two heartbeats of $heartbeatInterval, or one slow heartbeat pauses the node"
    }
    require(takeoverObservation >= heartbeatInterval.multipliedBy(2)) {
      "takeoverObservation $takeoverObservation must span at least two heartbeats of $heartbeatInterval, " +
        "or a live node with this id can be missed"
    }
  }
}
