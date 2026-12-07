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

  /** Coin the supply must stretch to per concurrent player, ground and NPC side together. */
  val coinsPerPlayer: Long = 1_000_000,

  val mint: Mint = Mint(),

  val treasuries: Treasuries = Treasuries(),

  val priceBand: PriceBand = PriceBand(),

  val census: Census = Census(),

  /** Share of its town's treasury a killed shopkeeper drops, times a random half to whole. */
  val shopkeeperDropShare: Double = 0.0003,

  val townWorks: TownWorkTerms = TownWorkTerms(),
  val repair: Repair = Repair(),
) {

  /** Share of a bar's gold that becomes coin is `recoveryBase + recoveryPerLevel × Minting level`, at most all. */
  data class Mint(
    val recoveryBase: Double = 0.5,
    val recoveryPerLevel: Double = 0.1,
  )

  /** Time constants of the daily treasury pass, in game-days. */
  data class Treasuries(
    /** How fast the reserve refills towns that hold less than their fair shares. */
    val reserveRefillTauDays: Double = 60.0,
    /** How fast a surplus over the fair shares goes back to the reserve. */
    val reserveDrainTauDays: Double = 30.0,
    /** How fast the towns even out between each other. */
    val balanceTauDays: Double = 30.0,
  )

  /** A town's price multiplier is `(treasury / fair share) ^ exponent`, held between [min] and [max]. */
  data class PriceBand(
    val exponent: Double = 0.5,
    val min: Double = 0.7,
    val max: Double = 1.4,
  )

  /**
   * A town smith charges [priceFactor] times what the town asks for the materials of one forge repair. Above the
   * shop's markup, so mending your own gear with bought materials stays cheaper.
   */
  data class Repair(
    val priceFactor: Double = 1.5,
  ) {
    init {
      require(priceFactor > 1 + Shop.SPREAD) { "economy.repair.price-factor must be above ${1 + Shop.SPREAD}" }
    }
  }

  /** How often the coin census counts, and how much drift it lets pass as coin in flight to the database. */
  data class Census(
    val intervalSeconds: Float = 600f,
    /** As a share of all coin I23 says exists. */
    val driftTolerance: Double = 1e-4,
  )

  /** One-time projects players fund at a town sign. */
  data class TownWorkTerms(
    val minDonation: Long = 100,
    /** Coin one master gives to one work per honor act. */
    val coinsPerHonor: Long = 10_000,
    val maxHonorPerWork: Int = 10,
    /** Donors named on a work's plaque. */
    val plaqueNames: Int = 5,
    val postOffice: PostOfficeWork = PostOfficeWork(),
    /** Gold a player village gives to become a Town, and a Town to become a City. */
    val townLevel: Long = 100_000,
    val cityLevel: Long = 250_000,
  )

  data class PostOfficeWork(
    val goal: Long = 250_000,
    /** Office levels the work adds, up to the highest level there is. */
    val levelBonus: Int = 1,
    /** Share of the usual freight fee a parcel sent from the office pays. */
    val freightFactor: Double = 0.85,
  )
}
