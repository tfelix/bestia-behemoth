package net.bestia.api.auth

import org.springframework.boot.context.properties.ConfigurationProperties

@ConfigurationProperties(prefix = "web-client")
data class WebClientProperties(
  /** login-server's `jwt.web-client-secret`. */
  val jwtSecret: String,
  val requestsPerMinute: Int = 600,
  val mapRequestsPerMinute: Int = 3000,
  /** Pages allowed to open the WebSocket: the app's own origin, which behind the proxy is not this server's. */
  val allowedOrigins: List<String> = emptyList(),
  /** How long a kick refuses older tokens. Longer than login-server's `jwt.web-client-token-minutes`. */
  val kickMemoryMinutes: Long = 20,
)
