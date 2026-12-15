package net.bestia.login.pow

import org.springframework.boot.context.properties.ConfigurationProperties

/**
 * The ALTCHA proof of work in front of every ceremony that starts a sign-in, a sign-up or a recovery.
 *
 * A difficulty is the largest number the browser may have to try. The browser tries half of it on average.
 */
@ConfigurationProperties(prefix = "proof-of-work")
data class ProofOfWorkConfig(
  /** Signs the challenges. Whoever knows it can mint solved challenges, so it is a secret like the JWT key. */
  val hmacKey: String,

  /** What a player solves while the server is calm. Small enough not to be noticed on a phone. */
  val baseDifficulty: Long = 50_000,

  /**
   * The ceiling under attack. A browser tries about 50,000 numbers a second per core, so this is a few seconds on a
   * laptop and up to ten on a slow phone. Higher would lock out honest players before attackers.
   */
  val maxDifficulty: Long = 1_000_000,

  /**
   * Started ceremonies per minute, summed over all addresses, that a calm server sees. Above it the difficulty rises
   * in proportion, so a flood spread over many addresses still pays for itself.
   */
  val calmCeremoniesPerMinute: Long = 120,

  val challengeTtlSeconds: Long = 120
)
