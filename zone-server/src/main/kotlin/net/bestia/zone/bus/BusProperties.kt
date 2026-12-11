package net.bestia.zone.bus

import org.springframework.boot.context.properties.ConfigurationProperties

@ConfigurationProperties(prefix = "bus")
data class BusProperties(
  val enabled: Boolean = true,
  val host: String = "",
  val port: Int = 6379,
  val username: String = "",
  val password: String = "",
  val nodeId: String,
  val maxInFlight: Int = 64,
  val directoryTtlSeconds: Long = 30,
  /** How long the login server sends an account back to the node it last played on. */
  val homeTtlSeconds: Long = 30L * 24 * 60 * 60,
)
