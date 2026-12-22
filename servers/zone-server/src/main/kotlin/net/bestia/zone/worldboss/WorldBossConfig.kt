package net.bestia.zone.worldboss

import org.springframework.boot.context.properties.ConfigurationProperties

/** What each boss does with its day is in `world-boss-routines.yml`. */
@ConfigurationProperties("world-bosses")
data class WorldBossConfig(
  /** How near a player must be for a boss to have a body. */
  val activationRadiusTiles: Long = 240,

  /** The farthest town a boss marches on, in a straight line from its lair. */
  val raidReachMetres: Double = 20_000.0,

  /** Real hours until the houses a boss wrecked stand again. */
  val rebuiltAfterHours: Long = 72,
)
