package net.bestia.zone.cluster

import org.springframework.boot.context.properties.ConfigurationProperties
import java.time.Duration

/**
 * @property nodeRegistration off only where several zones of one node id share a database on purpose: the tests.
 * @property publicEndpoint `host:port` a game client reaches this node's socket at.
 * @property heartbeatInterval how often the node says it is alive.
 * @property takeoverObservation how long a starting node watches a row a crash left behind, before it takes
 *   the node id. Several heartbeats long, so a live node is sure to be seen.
 */
@ConfigurationProperties(prefix = "zone.cluster")
data class ClusterConfig(
  val nodeRegistration: Boolean = true,
  val publicEndpoint: String = "localhost:8090",
  val heartbeatInterval: Duration = Duration.ofSeconds(2),
  val takeoverObservation: Duration = Duration.ofSeconds(6),
) {
  init {
    require(takeoverObservation >= heartbeatInterval.multipliedBy(2)) {
      "takeoverObservation $takeoverObservation must span at least two heartbeats of $heartbeatInterval, " +
        "or a live node with this id can be missed"
    }
  }
}
