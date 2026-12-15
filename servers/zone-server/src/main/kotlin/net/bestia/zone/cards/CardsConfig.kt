package net.bestia.zone.cards

import org.springframework.boot.context.properties.ConfigurationProperties

/** The knobs of the Bestiarium cards in the world. */
@ConfigurationProperties(prefix = "cards")
data class CardsConfig(
  val albumCapacity: Int = 1000,
  /** Off without the card table module, whatever this says. */
  val matchesEnabled: Boolean = true,
  val dealer: Dealer = Dealer(),
  val match: Match = Match(),
) {

  /** A chess clock: each master's time runs while the match waits for that master. */
  data class Match(
    val bankMinutes: Long = 10,
    /** Added for every move made in time. */
    val incrementSeconds: Long = 15,
  )

  data class Dealer(
    /** How many of the most populous settlements have a dealer. */
    val towns: Int = 3,
    /** Coins per unit, by item identifier. */
    val prices: Map<String, Long> = mapOf(
      "first_hunt_booster" to 1_000,
      "first_hunt_fire_starter" to 2_500,
      "first_hunt_water_starter" to 2_500,
      "first_hunt_earth_starter" to 2_500,
      "first_hunt_wind_starter" to 2_500,
      "first_hunt_holy_starter" to 2_500,
      "first_hunt_shadow_starter" to 2_500,
      "card_album" to 5_000,
    ),
    /** How many of a good each dealer sells in one ISO week; goods not named here have no limit. */
    val weeklyStock: Map<String, Int> = mapOf("first_hunt_booster" to 50),
    /** How long a killed dealer stays away. */
    val returnMinutes: Long = 60,
  )
}
