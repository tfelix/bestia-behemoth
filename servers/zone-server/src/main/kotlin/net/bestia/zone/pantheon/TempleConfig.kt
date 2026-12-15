package net.bestia.zone.pantheon

import org.springframework.boot.context.properties.ConfigurationProperties
import java.time.Duration

/**
 * How much of its god's favoured good a temple keeps, and how fast it uses it up, in units and per Bestia day.
 * A temple below [asksBelow] asks the town for more, and its god favours the masters who filled it for [favourLasts].
 */
@ConfigurationProperties(prefix = "temple")
data class TempleConfig(
  val stockFull: Int = 80,
  val usedPerDay: Int = 3,
  val asksBelow: Int = 20,
  val favourLasts: Duration = Duration.ofHours(24),
)
