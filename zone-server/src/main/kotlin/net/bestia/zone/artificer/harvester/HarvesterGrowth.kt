package net.bestia.zone.artificer.harvester

import java.util.Random
import kotlin.math.pow
import org.springframework.stereotype.Component

/**
 * The rules of a Mana Harvester as plain functions of its rank and the mana around it, read from [HarvesterConfig]
 * so a playtest can tune them. A tier is an index into [CRYSTALS], 0 for a plain Mana Crystal.
 */
@Component
class HarvesterGrowth(private val config: HarvesterConfig) {

  /**
   * Seconds one crystal takes at [density] for a harvester of [rank], or null where the land holds too little mana
   * to draw anything.
   */
  fun secondsPerCrystal(density: Double, rank: Int): Double? {
    if (density < config.minDensity) return null

    val base = config.minSeconds + config.scaleSeconds / density.pow(config.densityExponent)
    val cut = (config.timeCutPerLevel * rankOf(rank)).coerceIn(0.0, 0.9)

    return base * (1.0 - cut)
  }

  /** The chance of each step up the ladder, before the ceiling. */
  fun climbChance(rank: Int, density: Double, seed: String): Double {
    val p = config.climbBase +
      config.climbPerRank * rankOf(rank) / MAX_RANK +
      config.climbPerDensity * density.coerceIn(0.0, 1.0) +
      (config.seedBonus[seed] ?: 0.0)

    return p.coerceIn(0.0, 1.0)
  }

  /** Which crystal one grown from [seed] turns out to be. */
  fun rollTier(random: Random, rank: Int, density: Double, seed: String): Int {
    if (rankOf(rank) >= MAX_RANK && density >= config.riftbornMinDensity && random.nextDouble() < config.riftbornChance) {
      return RIFTBORN
    }

    val ceiling = ceilingTier(rank)
    val p = climbChance(rank, density, seed)
    var tier = 0
    while (tier < ceiling && random.nextDouble() < p) tier++

    return tier
  }

  /** Whether the harvester's rank grows a second crystal of the same tier this time. */
  fun growsTwo(random: Random, rank: Int): Boolean = random.nextDouble() < config.bonusChancePerLevel * rankOf(rank)

  /** Motes a crystal of [tier] takes out of the land; the same comes back when it shatters. */
  fun motesOf(tier: Int): Double = config.drainMotes * 2.0.pow(tier)

  companion object {
    const val MAX_RANK = 10

    /** The ladder, by `items.yml` identifier, lowest first. */
    val CRYSTALS = listOf(
      "mana_crystal", "blue_mana_crystal", "yellow_mana_crystal", "red_mana_crystal", "blackstar_crystal",
      "crystal_of_eternity", "primordial_riftborn_crystal",
    )

    /** What may be grown from: mana dust, the purer the better. */
    val SEEDS = listOf("mana_essence", "pure_mana_essence", "mana_concentrate")

    const val RIFTBORN = 6

    /** The highest tier rank [rank] climbs to: Blue at 1, Yellow at 3, Red at 5, Blackstar at 7, Eternity at 9. */
    fun ceilingTier(rank: Int): Int = ((rankOf(rank) + 1) / 2).coerceAtMost(RIFTBORN - 1)

    private fun rankOf(rank: Int): Int = rank.coerceIn(1, MAX_RANK)
  }
}
