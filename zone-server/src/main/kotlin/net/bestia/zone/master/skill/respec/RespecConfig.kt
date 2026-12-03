package net.bestia.zone.master.skill.respec

import org.springframework.boot.context.properties.ConfigurationProperties

/** What a priest asks for the rite of forgetting. See the respec section of the master basics docs page. */
@ConfigurationProperties(prefix = "economy.respec")
data class RespecConfig(

  /** The price of the first, second, ... respec in coins. The last one repeats for every respec after it. */
  val prices: List<Long> = listOf(1_000, 5_000, 10_000, 25_000, 50_000),
) {

  init {
    require(prices.isNotEmpty()) { "economy.respec.prices needs at least one price" }
  }

  /** The price of the next respec for a master who already had [respecs]. */
  fun priceAfter(respecs: Int): Long = prices[respecs.coerceAtMost(prices.lastIndex)]
}
