package net.bestia.zone.cluster.link

import java.time.Duration

/**
 * @property endpoint `host:port` the other nodes reach this node's link at. Blank for a node that runs alone.
 * @property callTimeout how long a call waits for its answer before it fails.
 */
data class LinkConfig(
  val endpoint: String = "",
  val callTimeout: Duration = Duration.ofSeconds(5),
)
