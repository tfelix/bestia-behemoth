package net.bestia.zone.economy

import org.springframework.boot.context.properties.ConfigurationProperties

/**
 * The economy's knobs. Every number is a starting value for balancing; the reasoning behind each is in
 * `docs/server/settlements/money-supply` and `docs/server/settlements/economy` in bestia-docs.
 *
 * The supply itself is not here: it is counted from the gold the generator placed, see [WorldMoneySupply].
 */
@ConfigurationProperties(prefix = "economy")
data class EconomyConfig(

  /** Share of the NPC half that opens in the world reserve; the rest is split between the town treasuries. */
  val reserveShare: Double = 0.5,

  /**
   * Coin one ore voxel of gold mints.
   *
   * The mint chain's free parameter: grade yields, ore per bar and coin per bar must agree with it, which
   * `MintChainValidator` checks at boot.
   */
  val coinsPerOreVoxel: Long = 10_000,

  /** Coin the supply must stretch to per concurrent player, held and unmined together. */
  val coinsPerPlayer: Long = 1_000_000,
)
