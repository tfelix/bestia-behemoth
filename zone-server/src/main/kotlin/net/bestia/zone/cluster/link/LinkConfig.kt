package net.bestia.zone.cluster.link

import java.time.Duration

/**
 * @property enabled off for a node that runs alone: it opens no link port and looks for no peers.
 * @property endpoint `host:port` the other nodes reach this node's link at. Blank for a node that runs alone.
 * @property port where the link listens. Reachable by the other nodes only: frames are not encrypted.
 * @property secret shared by all nodes of one cluster. A node that cannot prove it knows the secret is refused.
 * @property callTimeout how long a call waits for its answer before it fails.
 * @property maxFrameBytes the largest frame a node accepts. A larger one ends the connection.
 * @property maxQueuedBytes how much may wait unsent for one peer and stream. Past it the peer does not keep
 *   up, and its connection is closed and made anew.
 */
data class LinkConfig(
  val enabled: Boolean = false,
  val endpoint: String = "",
  val bindAddress: String = "0.0.0.0",
  val port: Int = 8190,
  val secret: String = "",
  val callTimeout: Duration = Duration.ofSeconds(5),
  val connectTimeout: Duration = Duration.ofSeconds(2),
  val maxFrameBytes: Int = 16 * 1024 * 1024,
  val maxQueuedBytes: Int = 64 * 1024 * 1024,
) {
  init {
    if (enabled) {
      require(endpoint.isNotBlank()) { "zone.cluster.link.endpoint must say where the other nodes reach this one" }
      require(secret.isNotBlank()) { "zone.cluster.link.secret must be set, and the same on every node" }
    }
  }
}
