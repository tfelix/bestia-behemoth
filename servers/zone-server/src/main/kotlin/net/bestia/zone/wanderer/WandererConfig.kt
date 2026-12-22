package net.bestia.zone.wanderer

import org.springframework.boot.context.properties.ConfigurationProperties
import java.time.ZoneId

@ConfigurationProperties("wanderers")
data class WandererConfig(
  val enabled: Boolean = true,

  /** How near a player must be for a company to have bodies. As for townsfolk. */
  val activationRadiusTiles: Long = 240,

  /** How far apart two stops may lie. Further ones are used only when nothing nearer fits. */
  val legMetres: Double = 25_000.0,

  /** The zone a game master's dates are meant in. */
  val timeZone: ZoneId = ZoneId.of("Europe/Berlin"),
)
