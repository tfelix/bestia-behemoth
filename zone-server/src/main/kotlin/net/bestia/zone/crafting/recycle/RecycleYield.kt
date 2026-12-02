package net.bestia.zone.crafting.recycle

import net.bestia.zone.battle.status.StatusValues
import net.bestia.zone.crafting.Recipe
import kotlin.math.floor
import kotlin.random.Random

/**
 * The odds and the share of a recycling, per
 * https://docs.bestia-game.net/docs/mechanics/items-crafting/natural-resources/#item-recycling. The docs' formulas
 * are in percentage points: INT 40 adds one point to the chance, not a hundred.
 */
object RecycleYield {

  /** Before the craft's usual clamp. Scavenger adds ten points a level. */
  fun chance(itemLevel: Int, attributes: StatusValues?, scavengerLevel: Int): Float {
    val intelligence = attributes?.intelligence ?: 0
    val dexterity = attributes?.dexterity ?: 0
    val points = intelligence / 40f + dexterity / 20f + SCAVENGER_POINTS * scavengerLevel

    return byLevel(itemLevel) + points / 100f
  }

  /** The share of each material that comes back. No skill adds to it. */
  fun reclaimShare(itemLevel: Int, attributes: StatusValues?): Double {
    val dexterity = attributes?.dexterity ?: 0
    val willpower = attributes?.willpower ?: 0
    val points = dexterity / 15.0 + willpower / 30.0

    return (byLevel(itemLevel) + points / 100.0).coerceAtMost(1.0)
  }

  /**
   * [share] of each material, rounded at random so that 1.4 gives one piece and a 40% chance of a second: the
   * average matches the docs, and a material named once still comes back now and then.
   */
  fun materialsOf(breakdown: ItemRecycling.Breakdown, share: Double, random: Random): List<Recipe.ItemStack> {
    return breakdown.materials.mapNotNull { material ->
      val exact = material.amount * share
      val whole = floor(exact).toInt()
      val amount = if (random.nextDouble() < exact - whole) whole + 1 else whole

      amount.takeIf { it > 0 }?.let { Recipe.ItemStack(material.itemId, it) }
    }
  }

  /** The base of both the chance and the share: the older the craft, the less of it survives. */
  private fun byLevel(itemLevel: Int): Float = when {
    itemLevel <= 20 -> 0.70f
    itemLevel <= 60 -> 0.50f
    else -> 0.30f
  }

  private const val SCAVENGER_POINTS = 10f
}
