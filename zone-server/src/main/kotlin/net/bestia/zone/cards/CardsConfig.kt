package net.bestia.zone.cards

import org.springframework.boot.context.properties.ConfigurationProperties

/** The knobs of the Bestiarium cards in the world. */
@ConfigurationProperties(prefix = "cards")
data class CardsConfig(
  val albumCapacity: Int = 1000,
)
