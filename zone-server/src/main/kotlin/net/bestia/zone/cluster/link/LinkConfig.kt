package net.bestia.zone.cluster.link

import java.time.Duration

/**
 * @property callTimeout how long a call waits for its answer before it fails.
 */
data class LinkConfig(
  val callTimeout: Duration = Duration.ofSeconds(5),
)
