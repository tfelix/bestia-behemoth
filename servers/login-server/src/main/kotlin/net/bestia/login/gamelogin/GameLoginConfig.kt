package net.bestia.login.gamelogin

import org.springframework.boot.context.properties.ConfigurationProperties

@ConfigurationProperties(prefix = "game-login")
data class GameLoginConfig(
  /** How long the player has to finish the browser half of the flow. */
  val sessionTtlSeconds: Long = 300,

  /**
   * Lifetime of the single-use code handed to the game's loopback listener. Short on purpose: the
   * hop from browser to listener is a redirect on the same machine, so anything beyond a few
   * seconds is only widening the window for a local process that managed to observe it.
   */
  val authorizationCodeTtlSeconds: Long = 60,

  /**
   * How long a client may keep resuming without touching a passkey again. Slides on every rotation,
   * so this is an inactivity timeout rather than a session length: it only expires a client that has
   * not started the game in that long.
   */
  val refreshTokenDays: Long = 30,

  /**
   * How long a spent refresh token still gets the successor it was spent for, while that one is unused. For a client
   * that never saw the answer: a page reloaded too early, or a line that broke. 0 turns it off.
   */
  val refreshRetrySeconds: Long = 30,

  /** Base URL the game is told to open. Must be one of `webauthn.origins`. */
  val publicBaseUrl: String,

  /** Base URL of the api-server, named to the game with every token. Without one the client works it out itself. */
  val apiBaseUrl: String? = null,

  /** How long a session opened for the account security page stays usable once signed in. */
  val manageSessionSeconds: Long = 900,

  /** Off only for plain-http development, where a browser would refuse to store a Secure cookie. */
  val bindingCookieSecure: Boolean = true
)
