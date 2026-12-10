package net.bestia.login.gamelogin

import org.springframework.boot.context.properties.ConfigurationProperties

@ConfigurationProperties(prefix = "web-client-login")
data class WebClientLoginConfig(
  /** The only pages a web client login may redirect to, compared exactly. Empty: web client login is off. */
  val redirectUris: List<String> = emptyList(),

  /** Where the refresh cookie is sent. The app reaches these endpoints through its own origin, under this path. */
  val refreshCookiePath: String = "/api/v1/auth/web-client",
)
