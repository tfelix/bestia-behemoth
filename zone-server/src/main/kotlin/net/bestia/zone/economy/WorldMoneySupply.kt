package net.bestia.zone.economy

import io.github.oshai.kotlinlogging.KotlinLogging
import net.bestia.worldgen.history.HistoryChannels
import net.bestia.worldgen.pop.EconomyChannels
import net.bestia.worldgen.resource.DepositChannels
import net.bestia.worldgen.resource.GoldEndowment
import net.bestia.worldgen.resource.GradeMix
import net.bestia.worldgen.resource.ResourceType
import net.bestia.worldgen.vector.FeatureKind
import net.bestia.worldgen.vector.PointMarker
import net.bestia.zone.world.WorldRecreatedEvent
import net.bestia.zone.world.WorldService
import org.springframework.context.event.EventListener
import org.springframework.stereotype.Service
import org.springframework.core.annotation.Order

/**
 * The world's coin supply: the gold the generator put in the ground, and as much again in NPC hands.
 *
 * Counted from the generated deposits rather than configured, so the two halves are equal on every seed. A
 * treasury is a share of the NPC half, which is what makes the treasuries sum to [treasuryHoldings].
 */
@Service
class WorldMoneySupply(
  private val worldService: WorldService,
  private val config: EconomyConfig,
) : MoneySupply {

  @Volatile
  private var cachedGround: Double? = null

  @Volatile
  private var cachedWeights: Map<Int, Double>? = null

  /** Coin the gold in the ground mints, at Minting's full recovery. */
  val groundCoins: Double
    get() {
      return cachedGround ?: synchronized(this) {
        cachedGround ?: countGround().also { cachedGround = it }
      }
    }

  /** Coin on the NPC side when the world is created: as much as the ground holds. */
  val npcHoldings: Double
    get() {
      return groundCoins
    }

  /** The part of [npcHoldings] the world reserve opens with. */
  val reserveAtCreation: Double
    get() {
      return npcHoldings * config.reserveShare
    }

  /** Coin across every settlement treasury once they all sit at their fair share. */
  val treasuryHoldings: Double
    get() {
      return npcHoldings - reserveAtCreation
    }

  override fun treasuryFor(population: Int, wealth: Double): Double {
    return shareOf(treasuryHoldings, weightOf(population, wealth), weights().values.sum())
  }

  /** Every settlement with a treasury: an economy marker, and somebody living there. */
  fun economyTowns(): Set<Int> {
    return weights().keys
  }

  private fun countGround(): Double {
    val goldTons = worldService.generated.world.features.all()
      .filterIsInstance<PointMarker>()
      .filter { it.kind == FeatureKind.ORE_DEPOSIT && it.resourceType() in GOLD }
      .sumOf { it.attribute(DepositChannels.TONS) }
    val coins = groundCoinsOf(goldTons, config.coinsPerOreVoxel)

    LOG.info {
      "Money supply: ${"%.1f".format(goldTons)} t of gold in the ground, worth ${coins.toLong()} coin(s); " +
        "as much again on the NPC side"
    }

    return coins
  }

  private fun PointMarker.resourceType(): ResourceType? {
    return ResourceType.entries.getOrNull(attribute(DepositChannels.TYPE).toInt())
  }

  private fun weights(): Map<Int, Double> {
    return cachedWeights ?: synchronized(this) {
      cachedWeights ?: weighTowns().also { cachedWeights = it }
    }
  }

  /**
   * Over the settlements [SettlementEconomyService.referenceOf] will actually answer for - an economy marker,
   * and somebody living there. A share taken against a wider total would allocate coin to a town no player can
   * ever trade in, and the treasuries would then not sum to [treasuryHoldings].
   */
  private fun weighTowns(): Map<Int, Double> {
    val features = worldService.generated.world.features.all()

    val withEconomy = features
      .filterIsInstance<PointMarker>()
      .filter { it.kind == FeatureKind.SETTLEMENT_ECONOMY }
      .mapNotNullTo(HashSet()) { runCatching { it.attribute(EconomyChannels.INDEX).toInt() }.getOrNull() }

    val weights = HashMap<Int, Double>()
    for (feature in features) {
      if (feature !is PointMarker || feature.kind != FeatureKind.SETTLEMENT_HISTORY) continue

      // A marker missing its channels costs that settlement its share rather than failing the boot, which
      // is `SettlementSiteIndex.build`'s reasoning for a hand-built feature in a test.
      runCatching {
        val index = feature.attribute(HistoryChannels.INDEX).toInt()
        if (index !in withEconomy) return@runCatching

        val population = feature.attribute(HistoryChannels.POPULATION).toInt()
        if (population > 0) weights[index] = weightOf(population, feature.attribute(HistoryChannels.WEALTH))
      }
    }

    return weights
  }

  @EventListener
  @Order(WorldRecreatedEvent.ListenerOrder.MONEY_SUPPLY)
  fun handleWorldRecreated(event: WorldRecreatedEvent) {
    cachedGround = null
    cachedWeights = null
  }

  companion object {

    /** Lode and placer: placer voxels break into the same gold ore. */
    private val GOLD = setOf(ResourceType.GOLD_LODE, ResourceType.GOLD_PLACER)

    private val MEAN_YIELD_KG = GradeMix().meanYieldKg

    fun groundCoinsOf(goldTons: Double, coinsPerOreVoxel: Long): Double {
      return GoldEndowment.voxelsForTons(goldTons, MEAN_YIELD_KG) * coinsPerOreVoxel
    }

    /**
     * The distribution key: wealth tilts a town's share without letting a rich hamlet outweigh a city.
     * The shape [PerResidentTreasury] already had, so switching to shares re-proportions nothing.
     */
    fun weightOf(population: Int, wealth: Double): Double {
      return population * (0.5 + wealth)
    }

    /** Zero for a world with nobody in it, where any share would be a division by nothing. */
    fun shareOf(holdings: Double, weight: Double, totalWeight: Double): Double {
      if (totalWeight <= 0.0) return 0.0

      return holdings * weight / totalWeight
    }

    private val LOG = KotlinLogging.logger { }
  }
}
